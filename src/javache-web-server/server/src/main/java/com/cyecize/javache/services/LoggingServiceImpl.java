package com.cyecize.javache.services;

import com.cyecize.ioc.annotations.Autowired;
import com.cyecize.ioc.annotations.Service;
import com.cyecize.javache.JavacheConfigValue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

@Service
public class LoggingServiceImpl implements LoggingService {

    private static final String LOGS_FILE_NAME = "javache.log";

    private final JavacheConfigService configService;

    private String filePath;

    @Autowired
    public LoggingServiceImpl(JavacheConfigService configService) {
        this.configService = configService;
        this.initLogsFile();
    }

    @Override
    public void info(Object msg, Object... params) {
        this.print("INFO", msg, params);
    }

    @Override
    public void warning(Object msg, Object... params) {
        this.print("WARNING", msg, params);
    }

    @Override
    public void error(Object msg, Object... params) {
        this.print("ERROR", msg, params);
    }

    @Override
    public void printStackTrace(Throwable throwable) {
        if (throwable == null) {
            return;
        }
        final ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try (PrintWriter printWriter = new PrintWriter(outputStream, true, StandardCharsets.UTF_8)) {
            throwable.printStackTrace(printWriter);
        }
        this.error(outputStream.toString(StandardCharsets.UTF_8));
    }

    private synchronized void print(String type, Object msg, Object... params) {
        final String raw = String.valueOf(msg);
        final String body;
        if (params != null && params.length > 0) {
            String formatted;
            try {
                formatted = String.format(raw, params);
            } catch (RuntimeException ex) {
                formatted = raw;
            }
            body = formatted;
        } else {
            body = raw;
        }

        final String formattedMsg = "[" + Instant.now() + "][" + type + "] " + body;
        System.out.println(formattedMsg);
        this.writeToFile(formattedMsg);
    }

    private void writeToFile(String msg) {
        if (this.filePath == null) {
            return;
        }
        try {
            final File file = new File(this.filePath);
            final File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            try (PrintWriter printer = new PrintWriter(new FileWriter(file, StandardCharsets.UTF_8, true))) {
                printer.println(msg);
            }
        } catch (IOException ex) {
            System.err.println("[LoggingService] Failed writing log file: " + ex.getMessage());
        }
    }

    private void initLogsFile() {
        final String logsDir = this.configService.getConfigParamString(JavacheConfigValue.JAVACHE_WORKING_DIRECTORY)
                + this.configService.getConfigParamString(JavacheConfigValue.LOGS_DIR_NAME);

        final File dir = new File(logsDir);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        this.filePath = new File(dir, LOGS_FILE_NAME).getPath();
    }
}
