package com.xianting.chat.service.asr;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig;
import com.k2fsa.sherpa.onnx.OfflineStream;
import com.k2fsa.sherpa.onnx.SileroVadModelConfig;
import com.k2fsa.sherpa.onnx.SpeechSegment;
import com.k2fsa.sherpa.onnx.Vad;
import com.k2fsa.sherpa.onnx.VadModelConfig;
import com.xianting.chat.common.ApiException;
import com.xianting.chat.config.AsrProperties;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * JVM 内本地语音识别引擎：sherpa-onnx JNI + SenseVoice（自带标点/ITN，中英日韩粤）。
 * 模型懒加载（约 600MB 内存），Semaphore 限制并发对齐 Python 服务的单并发锁，
 * 长音频经 silero VAD 切段后逐段识别拼接。
 */
@Slf4j
@Component
public class AsrEngine {

    /** silero VAD 固定窗口（512 样本 = 32ms @16kHz） */
    private static final int VAD_WINDOW = 512;

    private final AsrProperties properties;
    private final Semaphore semaphore;
    private final ExecutorService executor;

    private volatile OfflineRecognizer recognizer;

    public AsrEngine(AsrProperties properties) {
        this.properties = properties;
        this.semaphore = new Semaphore(Math.max(1, properties.getMaxConcurrent()));
        this.executor = Executors.newFixedThreadPool(Math.max(1, properties.getMaxConcurrent()), r -> {
            Thread t = new Thread(r, "asr-worker");
            t.setDaemon(true);
            return t;
        });
    }

    /** 识别 16kHz 单声道 float 采样；忙时抛 429，超时抛 504 */
    public String recognize(float[] samples) {
        if (!semaphore.tryAcquire()) {
            throw new ApiException(429, "正在处理另一个视频，请稍后重试");
        }
        try {
            ensureInitialized();
            return executor.submit(() -> doRecognize(samples))
                    .get(properties.getAsrTimeoutSec(), TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new ApiException(504, "语音识别超时，请更换更短的视频后重试");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(500, "语音识别被中断，请重试");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof ApiException api) {
                throw api;
            }
            log.error("语音识别失败", e.getCause());
            throw new ApiException(422, "语音识别失败，请稍后重试");
        } finally {
            semaphore.release();
        }
    }

    private String doRecognize(float[] samples) {
        Vad vad = new Vad(buildVadConfig());
        try {
            StringBuilder text = new StringBuilder();
            for (int offset = 0; offset < samples.length; offset += VAD_WINDOW) {
                int end = Math.min(offset + VAD_WINDOW, samples.length);
                float[] window = end - offset == VAD_WINDOW
                        ? Arrays.copyOfRange(samples, offset, end)
                        : Arrays.copyOfRange(samples, offset, samples.length);
                if (window.length < VAD_WINDOW) {
                    // 末尾不足一个窗口时补零，保证 VAD 消费完整
                    window = Arrays.copyOf(window, VAD_WINDOW);
                }
                vad.acceptWaveform(window);
                drainSegments(vad, text);
            }
            vad.flush();
            drainSegments(vad, text);
            return text.toString().trim();
        } finally {
            vad.release();
        }
    }

    private void drainSegments(Vad vad, StringBuilder text) {
        while (!vad.empty()) {
            SpeechSegment segment = vad.front();
            vad.pop();
            String segmentText = recognizeSegment(segment.getSamples());
            if (StringUtils.hasText(segmentText)) {
                if (text.length() > 0) {
                    text.append('\n');
                }
                text.append(segmentText.trim());
            }
        }
    }

    private String recognizeSegment(float[] samples) {
        OfflineStream stream = recognizer.createStream();
        try {
            stream.acceptWaveform(samples, AudioExtractor.SAMPLE_RATE);
            recognizer.decode(stream);
            return recognizer.getResult(stream).getText();
        } finally {
            stream.release();
        }
    }

    private void ensureInitialized() {
        if (recognizer != null) {
            return;
        }
        synchronized (this) {
            if (recognizer != null) {
                return;
            }
            Path modelDir = Path.of(properties.getModelDir());
            Path model = modelDir.resolve("model.int8.onnx");
            Path tokens = modelDir.resolve("tokens.txt");
            Path vadModel = Path.of(properties.getVadModel());
            if (!Files.isRegularFile(model) || !Files.isRegularFile(tokens)) {
                throw new ApiException(503, "本地语音模型缺失，请将 SenseVoice 模型放到 " + modelDir.toAbsolutePath());
            }
            if (!Files.isRegularFile(vadModel)) {
                throw new ApiException(503, "本地 VAD 模型缺失，请将 silero_vad.onnx 放到 " + vadModel.toAbsolutePath());
            }
            long start = System.currentTimeMillis();
            OfflineRecognizerConfig config = OfflineRecognizerConfig.builder()
                    .setFeatureConfig(FeatureConfig.builder()
                            .setSampleRate(AudioExtractor.SAMPLE_RATE)
                            .setFeatureDim(80)
                            .build())
                    .setOfflineModelConfig(OfflineModelConfig.builder()
                            .setSenseVoice(OfflineSenseVoiceModelConfig.builder()
                                    .setModel(model.toString())
                                    .setLanguage("auto")
                                    .setInverseTextNormalization(true)
                                    .build())
                            .setTokens(tokens.toString())
                            .setNumThreads(properties.getNumThreads())
                            .setDebug(false)
                            .setProvider("cpu")
                            .build())
                    .build();
            recognizer = new OfflineRecognizer(config);
            log.info("SenseVoice 本地模型加载完成，耗时 {}ms", System.currentTimeMillis() - start);
        }
    }

    private VadModelConfig buildVadConfig() {
        return VadModelConfig.builder()
                .setSileroVadModelConfig(SileroVadModelConfig.builder()
                        .setModel(properties.getVadModel())
                        .setThreshold(0.5f)
                        .setMinSilenceDuration(0.25f)
                        .setMinSpeechDuration(0.25f)
                        .setMaxSpeechDuration(20.0f)
                        .setWindowSize(VAD_WINDOW)
                        .build())
                .setSampleRate(AudioExtractor.SAMPLE_RATE)
                .setNumThreads(1)
                .setDebug(false)
                .build();
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
        OfflineRecognizer current = recognizer;
        if (current != null) {
            current.release();
            recognizer = null;
        }
    }
}
