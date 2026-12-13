package com.memap.storage.util;

import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.springframework.web.multipart.MultipartFile;

/** Extracts page count only for uploads that identify themselves as PDFs. */
public final class PdfPageCountReader {
  private PdfPageCountReader() { }

  public static Integer readPageCountIfPdf(MultipartFile file, String displayName) {
    String contentType = file.getContentType();
    String originalName = file.getOriginalFilename();
    boolean namedPdf = endsWithPdf(originalName) || endsWithPdf(displayName);
    boolean typedPdf = contentType != null && contentType.equalsIgnoreCase("application/pdf");
    boolean pdfSignature = false;
    if (!namedPdf && !typedPdf) {
      try (InputStream input = file.getInputStream()) {
        byte[] header = input.readNBytes(5);
        pdfSignature = header.length == 5 && header[0] == '%'
            && header[1] == 'P' && header[2] == 'D' && header[3] == 'F' && header[4] == '-';
      } catch (IOException ignored) {
        return null;
      }
    }
    if (!namedPdf && !typedPdf && !pdfSignature) return null;
    byte[] bytes;
    try {
      bytes = file.getBytes();
    } catch (IOException failure) {
      throw new AppException(ErrorCode.INVALID_PDF_DOCUMENT);
    }
    try (PDDocument document = Loader.loadPDF(bytes)) {
      int pageCount = document.getNumberOfPages();
      if (pageCount < 1) throw new AppException(ErrorCode.INVALID_PDF_DOCUMENT);
      return pageCount;
    } catch (InvalidPasswordException passwordRequired) {
      throw new AppException(ErrorCode.INVALID_PDF_DOCUMENT);
    } catch (IOException | RuntimeException malformed) {
      if (malformed instanceof AppException appException) throw appException;
      throw new AppException(ErrorCode.INVALID_PDF_DOCUMENT);
    }
  }

  private static boolean endsWithPdf(String name) {
    return name != null && name.toLowerCase(Locale.ROOT).endsWith(".pdf");
  }
}
