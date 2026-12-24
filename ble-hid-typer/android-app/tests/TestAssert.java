package com.bletyper.app.tests;

import java.util.Objects;

/**
 * Lightweight zero-dependency assertion helpers for pure Java unit tests.
 */
public final class TestAssert {
    private TestAssert() {
    }

    public static void fail(String message) {
        throw new AssertionError(message != null ? message : "Assertion failed");
    }

    public static void assertTrue(boolean condition, String message) {
        if (!condition) {
            fail(message != null ? message : "Expected true, but was false");
        }
    }

    public static void assertTrue(boolean condition) {
        assertTrue(condition, null);
    }

    public static void assertFalse(boolean condition, String message) {
        if (condition) {
            fail(message != null ? message : "Expected false, but was true");
        }
    }

    public static void assertFalse(boolean condition) {
        assertFalse(condition, null);
    }

    public static void assertNotNull(Object obj, String message) {
        if (obj == null) {
            fail(message != null ? message : "Expected non-null value, but was null");
        }
    }

    public static void assertNotNull(Object obj) {
        assertNotNull(obj, null);
    }

    public static void assertNull(Object obj, String message) {
        if (obj != null) {
            fail((message != null ? message + " | " : "") + "Expected null, but was <" + obj + ">");
        }
    }

    public static void assertNull(Object obj) {
        assertNull(obj, null);
    }

    public static void assertEquals(Object expected, Object actual, String message) {
        if (!Objects.equals(expected, actual)) {
            fail((message != null ? message + " | " : "")
                    + "Expected <" + expected + "> but was <" + actual + ">");
        }
    }

    public static void assertEquals(Object expected, Object actual) {
        assertEquals(expected, actual, null);
    }

    public static void assertEquals(int expected, int actual, String message) {
        if (expected != actual) {
            fail((message != null ? message + " | " : "")
                    + "Expected <" + expected + "> but was <" + actual + ">");
        }
    }

    public static void assertEquals(int expected, int actual) {
        assertEquals(expected, actual, null);
    }

    public static void assertEquals(long expected, long actual, String message) {
        if (expected != actual) {
            fail((message != null ? message + " | " : "")
                    + "Expected <" + expected + "> but was <" + actual + ">");
        }
    }

    public static void assertEquals(long expected, long actual) {
        assertEquals(expected, actual, null);
    }
}
