package com.xianting.chat.service.asr;

import com.xianting.chat.common.ApiException;
import com.xianting.chat.config.AsrProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * 调用 yt-dlp 独立二进制下载视频音频流，行为对齐原 Python 服务：
 * 公网 URL 校验（防 SSRF）、bestaudio、100MB/20 分钟限制、抖音域名不带 cookies。
 */
@Slf4j
@Component
public class VideoDownloader {

    private final AsrProperties properties;

    public VideoDownloader(AsrProperties properties) {
        this.properties = properties;
    }

    /**
     * 下载视频音频到 tempDir/source.*，返回下载到的文件。
     * 失败统一抛 ApiException，文案与 Python 服务保持一致。
     */
    public Path download(String videoUrl, Path tempDir) {
        validatePublicUrl(videoUrl);

        List<String> command = new ArrayList<>();
        command.add(binary("yt-dlp", properties.getYtdlpPath()));
        command.add("--format");
        command.add("bestaudio/best");
        command.add("--no-playlist");
        command.add("--max-filesize");
        command.add(String.valueOf(properties.getMaxDownloadSize()));
        command.add("--socket-timeout");
        command.add("20");
        command.add("--retries");
        command.add("1");
        command.add("--match-filter");
        command.add("duration<=" + properties.getMaxDurationSec());
        command.add("--no-warnings");
        command.add("-o");
        command.add(tempDir.resolve("source.%(ext)s").toString());

        if (StringUtils.hasText(properties.getCookiesFile()) && !isDouyin(videoUrl)) {
            Path cookies = Path.of(properties.getCookiesFile().replace("~", System.getProperty("user.home")));
            if (!Files.isRegularFile(cookies)) {
                throw new ApiException(422, "Cookie 文件不存在：" + cookies);
            }
            command.add("--cookies");
            command.add(cookies.toString());
        }
        command.add(videoUrl);

        ProcessRunner.Result result;
        try {
            result = ProcessRunner.run(command, tempDir, properties.getDownloadTimeoutSec());
        } catch (IOException e) {
            log.error("yt-dlp 启动失败", e);
            throw new ApiException(503, "未找到 yt-dlp，请安装后重试或配置 ASR_YTDLP_PATH");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(500, "下载被中断，请重试");
        }
        if (result.timedOut()) {
            throw new ApiException(422, "视频下载超时，请稍后重试或更换更短的视频");
        }

        Path source = findSource(tempDir);
        if (result.exitCode() != 0 || source == null) {
            log.warn("yt-dlp 下载失败 exit={} output={}", result.exitCode(), result.outputTail());
            throw new ApiException(422, "视频无法下载或时长超过20分钟");
        }
        return source;
    }

    private static Path findSource(Path tempDir) {
        try (Stream<Path> files = Files.list(tempDir)) {
            return files.filter(p -> p.getFileName().toString().startsWith("source."))
                    .findFirst().orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    private static String binary(String name, String configured) {
        return StringUtils.hasText(configured) ? configured : name;
    }

    /** 抖音域名不使用 cookies（浏览器 App-Bound 加密会导致直读失败） */
    private static boolean isDouyin(String videoUrl) {
        String host = URI.create(videoUrl).getHost();
        if (host == null) return false;
        host = host.toLowerCase(Locale.ROOT);
        return host.endsWith(".douyin.com") || host.endsWith(".iesdouyin.com");
    }

    /** 与 Python 版 validate_url 对齐：http/https、无 userinfo、DNS 解析后必须全部为公网地址 */
    static void validatePublicUrl(String value) {
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new ApiException(400, "请输入有效的视频链接");
        }
        String scheme = uri.getScheme();
        if ((!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                || !StringUtils.hasText(uri.getHost()) || uri.getUserInfo() != null) {
            throw new ApiException(400, "请输入有效的 http 或 https 视频链接");
        }
        try {
            for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
                if (!isGlobal(address)) {
                    throw new ApiException(400, "仅支持公网视频链接");
                }
            }
        } catch (UnknownHostException e) {
            throw new ApiException(400, "视频链接无法解析，请检查后重试");
        }
    }

    /** 等价于 Python ipaddress.ip_address(...).is_global 的常用范围判断 */
    private static boolean isGlobal(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;
            // 100.64.0.0/10 运营商级 NAT
            if (b0 == 100 && (b1 & 0xC0) == 64) return false;
            // 198.18.0.0/15 基准测试
            if (b0 == 198 && (b1 & 0xFE) == 18) return false;
            // 192.0.0.0/24、192.0.2.0/24、198.51.100.0/24、203.0.113.0/24 保留/文档段
            if (b0 == 192 && b1 == 0 && (bytes[2] & 0xFF) == 0) return false;
            if (b0 == 192 && b1 == 0 && (bytes[2] & 0xFF) == 2) return false;
            if (b0 == 198 && b1 == 51 && (bytes[2] & 0xFF) == 100) return false;
            if (b0 == 203 && b1 == 0 && (bytes[2] & 0xFF) == 113) return false;
        } else {
            // fc00::/7 IPv6 唯一本地地址（Java isSiteLocalAddress 只覆盖已废弃的 fec0::/10）
            if ((bytes[0] & 0xFE) == 0xFC) return false;
        }
        return true;
    }
}
