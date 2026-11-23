package de.augmentia.qoc.workflowrunner.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GlobalStatusTest {

    @Test
    void hasElevenValues() {
        assertEquals(11, GlobalStatus.values().length);
    }

    @Test
    void allValuesPresent() {
        for (String name : new String[]{"SUCCESS", "SUCCESS_WITH_CHANGES", "SUCCESS_NO_CHANGES",
                "RETRYABLE_FAILURE", "NON_RETRYABLE_FAILURE", "POLICY_REJECTED",
                "AWAITING_APPROVAL", "AWAITING_INPUT", "BUDGET_EXCEEDED", "TIMEOUT", "CANCELLED"}) {
            assertNotNull(GlobalStatus.valueOf(name));
        }
    }
}

class ErrorCodeTest {

    @Test
    void hasElevenCodes() {
        assertEquals(11, ErrorCode.values().length);
    }

    @Test
    void retryableFlags() {
        assertTrue(ErrorCode.ERR_COMPILE_API.retryable());
        assertFalse(ErrorCode.ERR_REWARD_HACKING.retryable());
        assertFalse(ErrorCode.ERR_POLICY_VIOLATION.retryable());
    }

    @Test
    void statusMapping() {
        assertEquals(GlobalStatus.NON_RETRYABLE_FAILURE, ErrorCode.ERR_REWARD_HACKING.status());
        assertEquals(GlobalStatus.POLICY_REJECTED, ErrorCode.ERR_POLICY_VIOLATION.status());
        assertEquals(GlobalStatus.RETRYABLE_FAILURE, ErrorCode.ERR_COMPILE_API.status());
    }

    @Test
    void fromString() {
        assertEquals(ErrorCode.ERR_COMPILE_API, ErrorCode.fromString("ERR_COMPILE_API"));
        assertEquals(ErrorCode.ERR_COMPILE_API, ErrorCode.fromString("compile_api"));
        assertNull(ErrorCode.fromString("NOPE"));
        assertNull(ErrorCode.fromString(null));
    }
}

class ErrorFingerprintTest {

    @Test
    void normalizeRemovesLineNumbers() {
        String n = ErrorFingerprint.normalize("error at Foo.java:42: something");
        assertFalse(n.contains("42"));
    }

    @Test
    void equality() {
        ErrorFingerprint a = new ErrorFingerprint("node_x", ErrorCode.ERR_COMPILE_API, "missing import Foo");
        ErrorFingerprint b = new ErrorFingerprint("node_x", ErrorCode.ERR_COMPILE_API, "missing  import  Foo");
        assertEquals(a, b);
    }

    @Test
    void differentNodesNotEqual() {
        ErrorFingerprint a = new ErrorFingerprint("node_x", ErrorCode.ERR_COMPILE_API, "msg");
        ErrorFingerprint b = new ErrorFingerprint("node_y", ErrorCode.ERR_COMPILE_API, "msg");
        assertNotEquals(a, b);
    }
}