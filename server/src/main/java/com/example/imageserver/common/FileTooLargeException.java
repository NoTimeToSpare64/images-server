package com.example.imageserver.common;

/** An (image) file is larger than allowed; results in 413 Content Too Large. */
public class FileTooLargeException extends RuntimeException {

    public FileTooLargeException(String message) {
        super(message);
    }
}
