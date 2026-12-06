package com.yubi.bond;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Comparator;

/** Runs every @Test method of the listed classes; exits non-zero on any failure. */
public final class TestRunner {
    private TestRunner() {}

    public static void main(String[] args) throws Exception {
        Class<?>[] suites = {DayCountTest.class, ScheduleTest.class, PricingTest.class, ElasticityTest.class,
                JsonApiTest.class};
        int pass = 0, fail = 0;
        long start = System.nanoTime();
        for (Class<?> c : suites) {
            Object inst = c.getDeclaredConstructor().newInstance();
            Method[] ms = c.getDeclaredMethods();
            Arrays.sort(ms, Comparator.comparing(Method::getName));
            for (Method m : ms) {
                if (!m.isAnnotationPresent(Test.class)) continue;
                try {
                    m.invoke(inst);
                    pass++;
                    System.out.println("  PASS " + c.getSimpleName() + "." + m.getName());
                } catch (InvocationTargetException e) {
                    fail++;
                    System.out.println("  FAIL " + c.getSimpleName() + "." + m.getName() + " -> " + e.getCause());
                }
            }
        }
        System.out.printf("%n%d passed, %d failed (%.1fs)%n", pass, fail, (System.nanoTime() - start) / 1e9);
        if (fail > 0) System.exit(1);
    }
}
