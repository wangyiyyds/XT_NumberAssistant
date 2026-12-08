package com.xianting.chat.service.asr;

import com.xianting.chat.common.ApiException;
import com.xianting.chat.config.AsrProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.List;

/**
 * ffmpeg 子进程转码为 16kHz 单声道 WAV，并用纯 Java 读为 sherpa-onnx 需要的 float[]。
 * 不使用 sherpa-onnx 的原生 WaveReader——它在格式不符时会直接退出 JVM。
 */
@Slf4j
@Component
public class AudioExtractor {

    static final int SAMPLE_RATE = 16000;

    private final AsrProperties properties;

    public AudioExtractor(AsrProperties properties) {
        this.properties = properties;
    }

    /** 对齐 Python 版：ffmpeg -nostdin -y -i <source> -vn -ar 16000 -ac 1 -t <maxDur> audio.wav */
    public Path extractToWav(Path source, Path tempDir) {
        String ffmpeg = StringUtils.hasText(properties.getFfmpegPath()) ? properties.getFfmpegPath() : "ffmpeg";
        Path output = tempDir.resolve("audio.wav");
        ProcessRunner.Result result;
        try {
            result = ProcessRunner.run(List.of(ffmpeg, "-nostdin", "-y", "-i", source.toString(),
                            "-vn", "-ar", String.valueOf(SAMPLE_RATE), "-ac", "1",
                            "-t", String.valueOf(properties.getMaxDurationSec()), output.toString()),
                    tempDir, properties.getFfmpegTimeoutSec());
        } catch (IOException e) {
            log.error("ffmpeg 启动失败", e);
            throw new ApiException(503, "未找到 ffmpeg，请安装后重试或配置 ASR_FFMPEG_PATH");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(500, "音频转码被中断，请重试");
        }
        if (result.timedOut()) {
            throw new ApiException(422, "音频转码超时，请稍后重试");
        }
        if (result.exitCode() != 0) {
            log.warn("ffmpeg 转码失败 exit={} output={}", result.exitCode(), result.outputTail());
            throw new ApiException(422, "视频音频无法解析，请更换链接后重试");
        }
        return output;
    }

    /** 读取 16-bit PCM WAV 为归一化 float[]（任意输入格式先经 javax.sound 重采样转换） */
    public float[] readWavAsFloats(Path wav) {
        AudioFormat target = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED,
                SAMPLE_RATE, 16, 1, 2, SAMPLE_RATE, false);
        try (AudioInputStream source = AudioSystem.getAudioInputStream(wav.toFile());
             AudioInputStream converted = AudioSystem.getAudioInputStream(target, source)) {
            byte[] bytes = converted.readAllBytes();
            float[] samples = new float[bytes.length / 2];
            ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < samples.length; i++) {
                samples[i] = buffer.getShort() / 32768.0f;
            }
            return samples;
        } catch (UnsupportedAudioFileException | IOException e) {
            log.error("WAV 读取失败: {}", wav, e);
            throw new ApiException(422, "视频音频无法解析，请更换链接后重试");
        }
    }
}
