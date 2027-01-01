package gecko.rest.config;

import java.lang.reflect.Method;

import org.junit.jupiter.api.Test;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Lazy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ensures {@link DesktopConfig#parentWatchdog(long)} is explicitly marked non-lazy
 * so it still initializes eagerly under {@code spring.main.lazy-initialization=true}.
 */
class DesktopConfigTest {

    @Test
    void parentWatchdogIsAnnotatedLazyFalse() throws Exception {
        Method method = DesktopConfig.class.getMethod("parentWatchdog", long.class);
        Lazy lazy = method.getAnnotation(Lazy.class);
        assertNotNull(lazy, "parentWatchdog bean method must carry @Lazy(false)");
        assertFalse(lazy.value(), "parentWatchdog must not be lazily initialized");
    }

    @Test
    void parentWatchdogInitializesEagerlyUnderGlobalLazyInit() {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ctx.addBeanFactoryPostProcessor(new LazyInitializationBeanFactoryPostProcessor());
            ctx.register(DesktopConfig.class);
            ctx.refresh();

            assertFalse(ctx.getBeanFactory().getBeanDefinition("parentWatchdog").isLazyInit(),
                    "parentWatchdog bean definition must stay eager under lazy-init");
            assertTrue(ctx.getDefaultListableBeanFactory().containsSingleton("parentWatchdog"),
                    "parentWatchdog singleton must be instantiated eagerly on refresh");
        }
    }
}
