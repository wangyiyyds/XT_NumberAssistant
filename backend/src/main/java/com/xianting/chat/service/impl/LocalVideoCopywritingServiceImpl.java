package com.xianting.chat.service.impl;

import com.xianting.chat.common.ApiException;
import com.xianting.chat.service.VideoCopywritingService;
import com.xianting.chat.service.asr.AsrEngine;
import com.xianting.chat.service.asr.AudioExtractor;
import com.xianting.chat.service.asr.VideoDownloader;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * 本地转写实现（app.asr.mode=local，默认）：yt-dlp 下载 → ffmpeg 抽 16kHz WAV →
 * sherpa-onnx SenseVoice 识别，全程在临时目录内完成，结束后递归清理。
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "app.asr", name = "mode", havingValue = "local", matchIfMissing = true)
public class LocalVideoCopywritingServiceImpl implements VideoCopywritingService {

    private final VideoDownloader videoDownloader;
    private final AudioExtractor audioExtractor;
    private final AsrEngine asrEngine;

    public LocalVideoCopywritingServiceImpl(VideoDownloader videoDownloader,
                                            AudioExtractor audioExtractor,
                                            AsrEngine asrEngine) {
        this.videoDownloader = videoDownloader;
        this.audioExtractor = audioExtractor;
        this.asrEngine = asrEngine;
    }

    @Override
    public String extract(String videoUrl) {
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("asr-");
            Path source = videoDownloader.download(videoUrl, tempDir);
            Path wav = audioExtractor.extractToWav(source, tempDir);
            float[] samples = audioExtractor.readWavAsFloats(wav);
            String text = asrEngine.recognize(samples);
            if (!StringUtils.hasText(text)) {
                throw new ApiException(422, "未识别到语音内容");
            }
            return text;
        } catch (ApiException e) {
            throw e;
        } catch (IOException e) {
            log.error("创建临时目录失败", e);
            throw new ApiException(500, "视频转写失败，请稍后重试");
        } catch (Exception e) {
            log.error("视频转写失败: {}", videoUrl, e);
            throw new ApiException(422, "视频解析或转写失败，请检查链接是否公开且可下载；部分平台需要登录或不支持解析");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void deleteRecursively(Path dir) {
        if (dir == null) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // Windows 上文件句柄未释放时删除可能失败，留待系统临时目录清理
                }
            });
        } catch (IOException e) {
            log.warn("临时目录清理失败: {}", dir, e);
        }
    }
}
