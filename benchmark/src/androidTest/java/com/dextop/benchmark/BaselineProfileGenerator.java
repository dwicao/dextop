package com.dextop.benchmark;

import androidx.benchmark.macro.junit4.BaselineProfileRule;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 * Generates a device-specific baseline profile for Dextop's cold-start path.
 *
 * Run on a connected device/emulator:
 *   ./gradlew :benchmark:connectedAndroidTest -PbaselineProfile
 * then copy the generated profile into app/src/main/baseline-prof.txt.
 */
@RunWith(JUnit4.class)
public class BaselineProfileGenerator {
    @Rule
    public BaselineProfileRule baselineProfileRule = new BaselineProfileRule();

    @Test
    public void generateStartupProfile() {
        baselineProfileRule.collect("com.dextop.browser", scope -> {
            scope.pressHome();
            scope.startActivityAndWait();
            scope.pressHome();
        });
    }
}
