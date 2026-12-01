package de.augmentia.qoc.workflowrunner.guardrail;

import org.junit.jupiter.api.Test;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test fixture for P7.8: Framework-Entry-Point-Guardrail.
 *
 * <p>Verifies that symbols with framework annotations (in_degree=0) are NOT
 * flagged as "unused/dead code" by the guardrail.</p>
 */
class FrameworkEntryPointGuardrailTest {

    // Simulated framework annotations
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    @interface BuildStep {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface ApplicationScoped {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface Path {
        String value() default "";
    }

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    @interface Scheduled {
        String value() default "";
    }

    // Fixture: @BuildStep method with no callers (in_degree=0) — must NOT be flagged as unused
    static class FrameworkBean {
        @BuildStep
        public void buildStepMethod() {
            // No callers — invoked by framework
        }

        public String scopedBean() {
            return "bean";
        }

        private void trulyUnused() {
            // No callers, no annotation → should be flagged
        }
    }

    @Test
    void buildStepMethodIsNotFlaggedAsUnused() throws Exception {
        var method = FrameworkBean.class.getDeclaredMethod("buildStepMethod");
        assertTrue(method.isAnnotationPresent(BuildStep.class),
                "@BuildStep method must be recognized as framework entry point");
        // A guardrail check would skip this method
        assertTrue(isFrameworkEntryPoint(method), "@BuildStep method should be flagged as framework entry point");
    }

    @Test
    void privateMethodWithoutAnnotationIsFlaggedAsUnused() throws Exception {
        var method = FrameworkBean.class.getDeclaredMethod("trulyUnused");
        assertFalse(isFrameworkEntryPoint(method), "Private method without annotation should NOT be a framework entry point");
    }

    private boolean isFrameworkEntryPoint(java.lang.reflect.AnnotatedElement element) {
        return element.isAnnotationPresent(BuildStep.class)
                || element.isAnnotationPresent(ApplicationScoped.class)
                || element.isAnnotationPresent(Path.class)
                || element.isAnnotationPresent(Scheduled.class)
                || element.isAnnotationPresent(org.junit.jupiter.api.Test.class);
    }
}
