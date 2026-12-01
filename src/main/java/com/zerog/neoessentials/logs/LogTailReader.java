package com.zerog.neoessentials.logs;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Efficient "tail -n" style reading of a log file, without ever loading the whole file into
 * memory. Reads backward from the end of the file in fixed-size chunks, stopping as soon as
 * enough newlines have been seen to cover the requested line count (or the start of the file
 * is reached), then splits only that trailing portion into lines.
 *
 * <p>This exists because {@code logs/latest.log} is polled every 1-2 seconds by the dashboard's
 * live log viewer, and can grow to tens/hundreds of MB over a long server uptime — reading and
 * splitting the entire file on every poll just to return the last N lines wastes both time and
 * heap.
 */
public final class LogTailReader {
    private static final int CHUNK_SIZE = 65536;

    private LogTailReader() {}

    /**
     * Returns up to {@code lineCount} of the last lines in {@code path}, in original file order.
     * Returns an empty list if the file doesn't exist, is empty, or can't be read.
     */
    public static List<String> readLastLines(Path path, int lineCount) {
        if (lineCount <= 0 || !Files.isRegularFile(path)) {
            return Collections.emptyList();
        }

        try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "r")) {
            long fileLength = raf.length();
            if (fileLength == 0) return Collections.emptyList();

            long pointer = fileLength;
            int newlinesSeen = 0;
            // Collected chunks, in reverse (last-read-first) order; reassembled below.
            java.util.List<byte[]> chunks = new java.util.ArrayList<>();

            // +1: we need one more newline than requested lines, to be sure the earliest line
            // we want isn't accidentally truncated (its own leading newline is what terminates
            // the line before it).
            int targetNewlines = lineCount + 1;

            while (pointer > 0 && newlinesSeen < targetNewlines) {
                int readSize = (int) Math.min(CHUNK_SIZE, pointer);
                pointer -= readSize;
                byte[] buffer = new byte[readSize];
                raf.seek(pointer);
                raf.readFully(buffer);
                for (byte b : buffer) {
                    if (b == '\n') newlinesSeen++;
                }
                chunks.add(buffer);
            }

            // Reassemble chunks in correct (forward) order.
            ByteArrayOutputStream combined = new ByteArrayOutputStream();
            for (int i = chunks.size() - 1; i >= 0; i--) {
                combined.write(chunks.get(i));
            }

            String tailText = combined.toString(StandardCharsets.UTF_8);
            String[] rawLines = tailText.split("\n", -1);

            // A file ending in '\n' produces a trailing empty element from split() that isn't
            // a real line - drop it.
            int end = rawLines.length;
            if (end > 0 && rawLines[end - 1].isEmpty()) {
                end--;
            }

            // If we didn't read all the way back to the start of the file, the first captured
            // element is a partial line (its real beginning is in an earlier, unread chunk) -
            // it must always be dropped, since it isn't a genuine line.
            int arrStart = (pointer > 0) ? 1 : 0;

            int start = Math.max(arrStart, end - lineCount);
            List<String> result = new java.util.ArrayList<>(Arrays.asList(rawLines).subList(Math.min(start, end), end));
            for (int i = 0; i < result.size(); i++) {
                result.set(i, stripTrailingCarriageReturn(result.get(i)));
            }
            return result;
        } catch (IOException e) {
            return Collections.emptyList();
        }
    }

    private static String stripTrailingCarriageReturn(String line) {
        if (line.endsWith("\r")) {
            return line.substring(0, line.length() - 1);
        }
        return line;
    }

    /**
     * Counts the total number of lines in {@code path} without retaining their content in
     * memory - just counts {@code '\n'} bytes via a small reusable buffer.
     */
    public static long countLines(Path path) {
        if (!Files.isRegularFile(path)) return 0;
        try (var in = Files.newInputStream(path)) {
            byte[] buffer = new byte[CHUNK_SIZE];
            long count = 0;
            int read;
            int lastByte = -1;
            while ((read = in.read(buffer)) != -1) {
                for (int i = 0; i < read; i++) {
                    if (buffer[i] == '\n') count++;
                }
                if (read > 0) lastByte = buffer[read - 1] & 0xFF;
            }
            // A final line with no trailing newline still counts as a line.
            if (lastByte != -1 && lastByte != '\n') count++;
            return count;
        } catch (IOException e) {
            return 0;
        }
    }
}
