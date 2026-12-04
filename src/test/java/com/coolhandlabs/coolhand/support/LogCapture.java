package com.coolhandlabs.coolhand.support;

import com.coolhandlabs.coolhand.internal.Log;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * Records what the library logs at {@code WARNING} and above while open, through java.util.logging
 * (the default {@code System.Logger} backend).
 */
public final class LogCapture implements AutoCloseable {
    private final Logger logger = Logger.getLogger(Log.LOGGER_NAME);
    private final List<LogRecord> records = new CopyOnWriteArrayList<>();
    private final Handler handler = new Handler() {
        @Override
        public void publish(LogRecord record) {
            records.add(record);
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
    };

    public LogCapture() {
        handler.setLevel(Level.WARNING);
        logger.addHandler(handler);
    }

    public List<String> warnings() {
        return messages(Level.WARNING);
    }

    public List<String> errors() {
        return messages(Level.SEVERE);
    }

    /** Warnings containing {@code fragment}. */
    public List<String> warningsContaining(String fragment) {
        return warnings().stream().filter(m -> m.contains(fragment)).toList();
    }

    /** Messages logged at exactly {@code level}. */
    private List<String> messages(Level level) {
        return records.stream().filter(r -> r.getLevel().equals(level)).map(LogRecord::getMessage).toList();
    }

    @Override
    public void close() {
        logger.removeHandler(handler);
    }
}
