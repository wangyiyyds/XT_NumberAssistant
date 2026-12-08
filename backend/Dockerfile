# 构建前先在宿主机执行：mvn -DskipTests package
# 然后在本目录：docker build -t xianting-chat .
#
# 基础镜像必须为 glibc 发行版（jammy），禁止 Alpine：
# sherpa-onnx JNI 原生库依赖 glibc，musl 下无法加载。
FROM eclipse-temurin:17-jre-jammy

# ffmpeg：音频抽取；curl/ca-certificates：下载 yt-dlp
# apt 换用 aliyun 镜像并强制 IPv4（构建环境 IPv6 DNS 解析后不可达，ubuntu 官方源会失败）
RUN sed -i 's|http://archive.ubuntu.com|https://mirrors.aliyun.com|g; s|http://security.ubuntu.com|https://mirrors.aliyun.com|g' /etc/apt/sources.list \
    && echo 'Acquire::ForceIPv4 "true";' > /etc/apt/apt.conf.d/99force-ipv4 \
    && apt-get update && apt-get install -y --no-install-recommends \
        ffmpeg curl ca-certificates \
    && rm -rf /var/lib/apt/lists/*

# yt-dlp 固定版本（与开发机一致），用自包含静态二进制 yt-dlp_linux（普通 yt-dlp
# 资产是依赖 Python 的 zipapp，JRE 镜像内无 Python）；经 ghproxy 镜像下载
# （GitHub 直连不通），海外环境构建可改回官方地址：
#   https://github.com/yt-dlp/yt-dlp/releases/download/<version>/yt-dlp_linux
ARG YTDLP_VERSION=2026.11.23
RUN curl -4 -fsSL -o /usr/local/bin/yt-dlp \
        "https://ghproxy.net/https://github.com/yt-dlp/yt-dlp/releases/download/${YTDLP_VERSION}/yt-dlp_linux" \
    && chmod +x /usr/local/bin/yt-dlp \
    && yt-dlp --version

WORKDIR /app

# ASR 模型（~241MB，不入 git，构建上下文需存在 backend/models/）
COPY models/ ./models/
COPY target/chat-backend-1.0.0.jar app.jar

ENV SPRING_PROFILES_ACTIVE=prod \
    ASR_MODE=local \
    ASR_MODEL_DIR=/app/models/sherpa-onnx-sense-voice \
    ASR_VAD_MODEL=/app/models/silero_vad.onnx \
    JAVA_OPTS=-Xmx2g

EXPOSE 8080

# prod 必需环境变量（运行时传入，无默认值）：
#   MYSQL_URL / MYSQL_USERNAME / MYSQL_PASSWORD / JWT_SECRET / DEEPSEEK_API_KEY
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -Dfile.encoding=UTF-8 -jar app.jar"]
