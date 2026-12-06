package com.wateraudit.exception;

/**
 * Checked exception thrown when adding a unit whose ID already exists.
 */
public class DuplicateUnitException extends Exception {
    public DuplicateUnitException(String message) {
        super(message);
    }
}
