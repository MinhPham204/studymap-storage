package com.memap.storage.util;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Reads the authoritative movie duration from an ISO BMFF MP4 mvhd atom. */
public final class Mp4DurationReader {
  private Mp4DurationReader() { }

  public static Long readMillis(InputStream source) throws IOException {
    DataInputStream in = new DataInputStream(source);
    while (true) {
      long size;
      try { size = Integer.toUnsignedLong(in.readInt()); }
      catch (java.io.EOFException end) { return null; }
      String type = new String(in.readNBytes(4), java.nio.charset.StandardCharsets.US_ASCII);
      long header = 8;
      if (size == 1) { size = in.readLong(); header = 16; }
      if (size < header || size > Integer.MAX_VALUE * 4L) return null;
      long payload = size - header;
      if ("moov".equals(type)) return readMoov(in, payload);
      in.skipNBytes(payload);
    }
  }

  private static Long readMoov(DataInputStream in, long remaining) throws IOException {
    while (remaining >= 8) {
      long size = Integer.toUnsignedLong(in.readInt());
      String type = new String(in.readNBytes(4), java.nio.charset.StandardCharsets.US_ASCII);
      long header = 8;
      if (size == 1) { size = in.readLong(); header = 16; }
      if (size < header || size > remaining) return null;
      long payload = size - header;
      if ("mvhd".equals(type)) return readMovieHeader(in, payload);
      in.skipNBytes(payload);
      remaining -= size;
    }
    return null;
  }

  private static Long readMovieHeader(DataInputStream in, long payload) throws IOException {
    if (payload < 20) return null;
    int version = in.readUnsignedByte();
    in.skipNBytes(3);
    long timescale;
    long units;
    if (version == 0 && payload >= 20) {
      in.skipNBytes(8);
      timescale = Integer.toUnsignedLong(in.readInt());
      units = Integer.toUnsignedLong(in.readInt());
    } else if (version == 1 && payload >= 32) {
      in.skipNBytes(16);
      timescale = Integer.toUnsignedLong(in.readInt());
      units = in.readLong();
    } else return null;
    if (timescale <= 0 || units <= 0) return null;
    double millis = (double) units * 1000.0 / timescale;
    return Double.isFinite(millis) && millis >= 1000 && millis <= 86_400_000
        ? Math.round(millis) : null;
  }
}
