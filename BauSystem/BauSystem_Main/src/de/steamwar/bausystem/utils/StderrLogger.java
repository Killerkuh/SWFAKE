/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
 *
 *   This program is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU Affero General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   This program is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *   GNU Affero General Public License for more details.
 *
 *   You should have received a copy of the GNU Affero General Public License
 *   along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.steamwar.bausystem.utils;

import org.bukkit.Bukkit;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns stderr output into log records: one record per printed stack trace instead of one per line.
 * Lines are collected per writing thread, because the output of threads printing at the same time arrives interleaved.
 * This assumes the thread that prints a stack trace also writes its bytes, which holds unless a shared buffered writer sits in between.
 * Writing only collects the lines, {@link #logFinished(boolean)} logs them, so nothing is logged while a thread holds the stderr lock.
 */
public class StderrLogger extends OutputStream {

    private static final long QUIET_NANOS = TimeUnit.MILLISECONDS.toNanos(200);
    private static final String CAUSED_BY = "Caused by: ";
    private static final Pattern FRAME = Pattern.compile("\tat (.+)\\.([^.(]+)\\((.*)\\)");
    private static final Pattern SOURCE_LINE = Pattern.compile("(.*):(\\d{1,9})");
    private static final Pattern COMMON_FRAMES = Pattern.compile("\t\\.\\.\\. (\\d{1,9}) more");

    private final Map<Thread, ThreadOutput> outputs = new IdentityHashMap<>();
    private final Queue<String> finished = new ConcurrentLinkedQueue<>();

    @Override
    public synchronized void write(int b) {
        output().write(b);
    }

    @Override
    public synchronized void write(byte[] b, int off, int len) {
        Objects.checkFromIndexSize(off, len, b.length);
        ThreadOutput output = output();
        for (int i = off; i < off + len; i++) {
            output.write(b[i]);
        }
    }

    private ThreadOutput output() {
        return outputs.computeIfAbsent(Thread.currentThread(), thread -> new ThreadOutput());
    }

    /**
     * Logs all finished blocks. Unless {@code includeCurrent} is set, the block a thread is still writing is only logged once that thread was quiet for a moment or has ended, so a stack trace is not split while it is printed.
     */
    public void logFinished(boolean includeCurrent) {
        synchronized (this) {
            long now = System.nanoTime();
            Iterator<Map.Entry<Thread, ThreadOutput>> iterator = outputs.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<Thread, ThreadOutput> entry = iterator.next();
                ThreadOutput output = entry.getValue();
                boolean ended = includeCurrent || !entry.getKey().isAlive();
                if (ended && output.line.size() > 0) {
                    // Nobody completes the unfinished line anymore
                    output.write('\n');
                }
                if (ended || now - output.lastWrite >= QUIET_NANOS) {
                    output.finishBlock();
                    if (output.line.size() == 0) {
                        iterator.remove();
                    }
                }
            }
        }

        String text;
        while ((text = finished.poll()) != null) {
            log(text);
        }
    }

    private final class ThreadOutput {
        private final ByteArrayOutputStream line = new ByteArrayOutputStream();
        private final StringBuilder block = new StringBuilder();
        private long lastWrite;

        private void write(int b) {
            lastWrite = System.nanoTime();
            if (b != '\n') {
                line.write(b);
                return;
            }

            String text = line.toString(StandardCharsets.UTF_8);
            line.reset();
            if (text.endsWith("\r")) {
                text = text.substring(0, text.length() - 1);
            }
            if (!text.startsWith("\t") && !text.startsWith(CAUSED_BY)) {
                finishBlock();
            }
            if (block.length() > 0) {
                block.append('\n');
            }
            block.append(text);
        }

        private void finishBlock() {
            if (block.length() == 0) return;

            finished.add(block.toString());
            block.setLength(0);
        }
    }

    private static void log(String text) {
        Level level = text.contains("SLF4J") ? Level.INFO : Level.WARNING;
        StderrTrace trace = StderrTrace.parse(text.split("\n"));
        if (trace == null) {
            Bukkit.getLogger().log(level, text);
        } else {
            Bukkit.getLogger().log(level, trace.getMessage(), trace);
        }
    }

    /**
     * A stack trace rebuilt from its printed form, so it is stored and grouped like a logged exception.
     */
    private static final class StderrTrace extends Throwable {

        private StderrTrace(String header, List<StackTraceElement> frames, StderrTrace cause) {
            super(header, cause, false, true);
            setStackTrace(frames.toArray(new StackTraceElement[0]));
        }

        /**
         * @return null if the lines contain no stack frame
         */
        private static StderrTrace parse(String[] lines) {
            List<String> headers = new ArrayList<>();
            List<List<StackTraceElement>> frames = new ArrayList<>();
            headers.add(lines[0]);
            frames.add(new ArrayList<>());
            boolean hasFrames = false;

            for (int i = 1; i < lines.length; i++) {
                Matcher frame = FRAME.matcher(lines[i]);
                Matcher commonFrames = COMMON_FRAMES.matcher(lines[i]);
                if (lines[i].startsWith(CAUSED_BY)) {
                    headers.add(lines[i].substring(CAUSED_BY.length()));
                    frames.add(new ArrayList<>());
                } else if (frame.matches()) {
                    frames.get(frames.size() - 1).add(frame(frame));
                    hasFrames = true;
                } else if (commonFrames.matches() && frames.size() > 1) {
                    // A cause omits the frames it shares with the end of the enclosing trace
                    List<StackTraceElement> enclosing = frames.get(frames.size() - 2);
                    int common = Math.min(Integer.parseInt(commonFrames.group(1)), enclosing.size());
                    frames.get(frames.size() - 1).addAll(enclosing.subList(enclosing.size() - common, enclosing.size()));
                }
            }
            if (!hasFrames) return null;

            StderrTrace trace = null;
            for (int i = headers.size() - 1; i >= 0; i--) {
                trace = new StderrTrace(headers.get(i), frames.get(i), trace);
            }
            return trace;
        }

        private static StackTraceElement frame(Matcher frame) {
            String source = frame.group(3);
            Matcher sourceLine = SOURCE_LINE.matcher(source);
            if (sourceLine.matches()) {
                return new StackTraceElement(frame.group(1), frame.group(2), sourceLine.group(1), Integer.parseInt(sourceLine.group(2)));
            }
            if (source.equals("Native Method")) {
                return new StackTraceElement(frame.group(1), frame.group(2), null, -2);
            }
            return new StackTraceElement(frame.group(1), frame.group(2), source.equals("Unknown Source") ? null : source, -1);
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }

        @Override
        public String toString() {
            return getMessage();
        }
    }
}
