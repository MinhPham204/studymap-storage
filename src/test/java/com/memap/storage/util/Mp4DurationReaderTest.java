package com.memap.storage.util;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import org.junit.jupiter.api.Test;

class Mp4DurationReaderTest {
  @Test void readsMovieHeaderAfterOtherAtoms() throws Exception {
    var bytes = new ByteArrayOutputStream();
    var out = new DataOutputStream(bytes);
    out.writeInt(12); out.writeBytes("ftyp"); out.writeInt(0);
    out.writeInt(40); out.writeBytes("moov");
    out.writeInt(32); out.writeBytes("mvhd");
    out.writeInt(0); out.writeLong(0); out.writeInt(1000); out.writeInt(9000);
    out.writeInt(0);
    assertEquals(9000L, Mp4DurationReader.readMillis(new ByteArrayInputStream(bytes.toByteArray())));
  }

  @Test void returnsNullWhenNoMovieHeader() throws Exception {
    assertNull(Mp4DurationReader.readMillis(new ByteArrayInputStream(new byte[0])));
  }
}
