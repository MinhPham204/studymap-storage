package com.memap.storage.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.memap.storage.exception.AppException;
import java.io.ByteArrayOutputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class PdfPageCountReaderTest {
  @Test
  void readsSingleAndMultiplePagePdfs() throws Exception {
    assertThat(read(pdf(1), "one.pdf", "application/pdf")).isEqualTo(1);
    assertThat(read(pdf(3), "three.pdf", "application/pdf")).isEqualTo(3);
  }

  @Test
  void detectsPdfSignatureEvenWhenNameAndMimeAreGeneric() throws Exception {
    assertThat(read(pdf(2), "upload.bin", "application/octet-stream")).isEqualTo(2);
  }

  @Test
  void ignoresNonPdfUploads() {
    assertThat(read(new byte[]{1, 2, 3}, "image.png", "image/png")).isNull();
  }

  @Test
  void rejectsMalformedAndZeroPagePdfs() throws Exception {
    assertThatThrownBy(() -> read(new byte[]{1, 2, 3}, "broken.pdf", "application/pdf"))
        .isInstanceOf(AppException.class);
    assertThatThrownBy(() -> read(pdf(0), "empty.pdf", "application/pdf"))
        .isInstanceOf(AppException.class);
  }

  @Test
  void rejectsPasswordProtectedPdfsWithoutCredentials() throws Exception {
    assertThatThrownBy(() -> read(encryptedPdf(), "locked.pdf", "application/pdf"))
        .isInstanceOf(AppException.class);
  }

  private Integer read(byte[] content, String name, String type) {
    return PdfPageCountReader.readPageCountIfPdf(new MockMultipartFile("file", name, type, content), name);
  }

  private byte[] pdf(int pages) throws Exception {
    try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
      for (int page = 0; page < pages; page++) document.addPage(new PDPage());
      document.save(output);
      return output.toByteArray();
    }
  }

  private byte[] encryptedPdf() throws Exception {
    try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
      document.addPage(new PDPage());
      StandardProtectionPolicy policy = new StandardProtectionPolicy("owner-secret", "user-secret", new AccessPermission());
      policy.setEncryptionKeyLength(128);
      document.protect(policy);
      document.save(output);
      return output.toByteArray();
    }
  }
}
