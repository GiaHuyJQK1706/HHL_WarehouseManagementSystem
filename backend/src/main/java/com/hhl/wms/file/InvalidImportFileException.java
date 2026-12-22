package com.hhl.wms.file;

/** File import không đọc được hoặc sai mẫu; {@code ImportService} đổi thành 400 SYSS-0012. */
public class InvalidImportFileException extends Exception {

    public InvalidImportFileException(String message) {
        super(message);
    }

    public InvalidImportFileException(String message, Throwable cause) {
        super(message, cause);
    }
}
