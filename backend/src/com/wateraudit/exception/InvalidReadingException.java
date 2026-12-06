package com.wateraudit.exception;

/**
 * Checked exception thrown when a water reading fails validation
 * (negative values, future date, or night flow exceeding total usage).
 */
public class InvalidReadingException extends Exception {
    public InvalidReadingException(String message) {
        super(message);
    }
}
