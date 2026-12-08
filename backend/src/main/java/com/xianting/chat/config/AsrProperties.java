package com.xianting.chat.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 本地语音转写（sherpa-onnx + SenseVoice）相关配置，前缀 app.asr。 */
@Data
@Component
@ConfigurationProperties(prefix = "app.asr")
public class AsrProperties {

    /** local=JVM 内 sherpa-onnx 本地推理；remote=旧的 Python 转写服务（app.video-transcription.*） */
    private String mode = "local";

    /** SenseVoice 模型目录，需包含 model.int8.onnx 与 tokens.txt */
    private String modelDir = "./models/sherpa-onnx-sense-voice";

    /** silero VAD 模型文件 */
    private String vadModel = "./models/silero_vad.onnx";

    /** yt-dlp 可执行文件路径，留空表示从 PATH 查找 */
    private String ytdlpPath = "";

    /** ffmpeg 可执行文件路径，留空表示从 PATH 查找 */
    private String ffmpegPath = "";

    private int downloadTimeoutSec = 300;
    private int ffmpegTimeoutSec = 180;
    private int asrTimeoutSec = 300;

    /** 同时进行的转写任务数，超出直接返回 429 语义错误（对齐 Python 服务的单并发锁） */
    private int maxConcurrent = 1;

    /** yt-dlp --max-filesize，字节 */
    private long maxDownloadSize = 100L * 1024 * 1024;

    /** 视频最长时长（秒），超长不下载；同时是 ffmpeg -t 截断值 */
    private int maxDurationSec = 1200;

    /** Netscape cookies.txt 路径，抖音域名不使用；留空不传 cookies */
    private String cookiesFile = "";

    /** sherpa-onnx 推理线程数 */
    private int numThreads = 2;
}
