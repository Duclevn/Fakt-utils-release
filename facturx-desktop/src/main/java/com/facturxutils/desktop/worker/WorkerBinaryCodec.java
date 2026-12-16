package com.facturxutils.desktop.worker;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * The bounded binary form of the worker's typed results: texts as a length and UTF-8 bytes, lists as a
 * count, each checked against its limit when written and when read. {@code what} names the data in the
 * messages ("Peppol lookup data").
 */
final class WorkerBinaryCodec {
    private final String what;
    private final int maxFieldBytes;
    private final int maxListItems;

    WorkerBinaryCodec(String what, int maxFieldBytes, int maxListItems) {
        this.what = what;
        this.maxFieldBytes = maxFieldBytes;
        this.maxListItems = maxListItems;
    }

    DataInputStream open(byte[] encoded, int limit) throws IOException {
        if (encoded == null || encoded.length == 0 || encoded.length > limit) {
            throw new IOException(what + " is empty or exceeds its size limit.");
        }
        return new DataInputStream(new ByteArrayInputStream(encoded));
    }

    void requireEnd(DataInputStream input) throws IOException {
        if (input.read() != -1) {
            throw new IOException(what + " contains trailing bytes.");
        }
    }

    void writeCount(DataOutputStream output, int count) throws IOException {
        if (count < 0 || count > maxListItems) {
            throw new IOException(what + " has too many items.");
        }
        output.writeInt(count);
    }

    int readCount(DataInputStream input) throws IOException {
        int count = input.readInt();
        if (count < 0 || count > maxListItems) {
            throw new IOException(what + " has an invalid item count.");
        }
        return count;
    }

    void writeInstant(DataOutputStream output, Instant instant) throws IOException {
        output.writeBoolean(instant != null);
        if (instant != null) {
            output.writeLong(instant.getEpochSecond());
            output.writeInt(instant.getNano());
        }
    }

    Instant readInstant(DataInputStream input) throws IOException {
        if (!input.readBoolean()) {
            return null;
        }
        long seconds = input.readLong();
        int nanos = input.readInt();
        try {
            return Instant.ofEpochSecond(seconds, nanos);
        } catch (RuntimeException exception) {
            throw new IOException(what + " contains an invalid time.", exception);
        }
    }

    <E extends Enum<E>> E readEnum(DataInputStream input, Class<E> type) throws IOException {
        String name = readString(input);
        try {
            return Enum.valueOf(type, name);
        } catch (IllegalArgumentException exception) {
            throw new IOException(what + " contains an unknown " + type.getSimpleName() + ".", exception);
        }
    }

    void writeString(DataOutputStream output, String value) throws IOException {
        byte[] bytes = (value == null ? "" : value).getBytes(StandardCharsets.UTF_8);
        if (bytes.length > maxFieldBytes) {
            throw new IOException(what + " field exceeds its size limit.");
        }
        output.writeInt(bytes.length);
        output.write(bytes);
    }

    String readString(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > maxFieldBytes) {
            throw new IOException(what + " field has an invalid size.");
        }
        byte[] bytes = input.readNBytes(length);
        if (bytes.length != length) {
            throw new EOFException(what + " field is truncated.");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
