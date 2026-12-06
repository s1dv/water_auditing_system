package com.wateraudit.exception;

/**
 * Checked exception thrown when a requested unit ID does not exist.
 */
public class UnitNotFoundException extends Exception {
    public UnitNotFoundException(String message) {
        super(message);
    }
}
