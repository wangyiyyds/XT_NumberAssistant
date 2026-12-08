package com.xianting.chat.service.asr;

import lombok.extern.slf4j.Slf4j;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 外部子进程（yt-dlp / ffmpeg）执行工具：合并读取输出防止管道阻塞，超时强杀，
 * 仅保留末尾若干行用于日志与错误提示。
 */
@Slf4j
final class ProcessRunner {

    private static final int TAIL_LINES = 30;

    private ProcessRunner() {
    }

    record Result(int exitCode, List<String> outputTail, boolean timedOut) {
    }

    static Result run(List<String> command, Path workDir, long timeoutSec) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        if (workDir != null) {
            builder.directory(workDir.toFile());
        }
        log.debug("执行子进程: {}", String.join(" ", command));
        Process process = builder.start();
        Deque<String> tail = new ArrayDeque<>();
        Thread reader = new Thread(() -> drain(process, tail), "proc-reader-" + command.get(0));
        reader.setDaemon(true);
        reader.start();

        boolean finished = process.waitFor(timeoutSec, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
            reader.join(2000);
            return new Result(-1, snapshot(tail), true);
        }
        reader.join(5000);
        return new Result(process.exitValue(), snapshot(tail), false);
    }

    private static List<String> snapshot(Deque<String> tail) {
        synchronized (tail) {
            return List.copyOf(tail);
        }
    }

    private static void drain(Process process, Deque<String> tail) {
        // 控制台输出可能含非 UTF-8 字节，用系统默认编码尽量还原可读文本
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), Charset.defaultCharset()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                synchronized (tail) {
                    if (tail.size() >= TAIL_LINES) {
                        tail.removeFirst();
                    }
                    tail.addLast(line);
                }
            }
        } catch (IOException ignored) {
            // 进程被强杀时流关闭属正常情况
        }
    }

}
