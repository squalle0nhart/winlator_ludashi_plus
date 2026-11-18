package com.winlator.cmod.inputcontrols;

import android.view.InputDevice;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.InputDeviceBuilder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ExternalControllerTest {
    @Test
    public void rejectsXiaomiUinputEvenWhenAndroidReportsGamepadSources() {
        assertFalse(ExternalController.isGameController(gamepad("Uinput-xiaomi", false)));
        assertFalse(ExternalController.isGameController(gamepad("ui-input-xiaomi", false)));
    }

    @Test
    public void stillAcceptsPhysicalControllers() {
        assertTrue(ExternalController.isGameController(gamepad("Xbox Wireless Controller", true)));
        assertTrue(ExternalController.isGameController(gamepad("Built-in Gamepad", false)));
    }

    @Test
    public void triggerModesPreserveAnalogAndSupportDigitalFallback() {
        assertEquals(0.35f, ExternalController.resolveTriggerValue(ExternalController.TRIGGER_IS_AXIS, 0.35f, false), 0f);
        assertEquals(0f, ExternalController.resolveTriggerValue(ExternalController.TRIGGER_IS_BUTTON, 0.35f, false), 0f);
        assertEquals(0f, ExternalController.resolveTriggerValue(ExternalController.TRIGGER_IS_BUTTON, 0.75f, false), 0f);
        assertEquals(1f, ExternalController.resolveTriggerValue(ExternalController.TRIGGER_IS_BUTTON, 0.75f, true), 0f);
        assertEquals(1f, ExternalController.resolveTriggerValue(ExternalController.TRIGGER_IS_BOTH, 0f, true), 0f);
        assertEquals(0.35f, ExternalController.resolveTriggerValue(ExternalController.TRIGGER_IS_BOTH, 0.35f, true), 0f);
        assertEquals(ExternalController.TRIGGER_IS_AXIS, ExternalController.normalizeTriggerType(-1));
        assertEquals(ExternalController.TRIGGER_IS_BOTH, ExternalController.normalizeTriggerType(ExternalController.TRIGGER_IS_BOTH));
    }

    private static InputDevice gamepad(String name, boolean external) {
        return InputDeviceBuilder.newBuilder()
                .setId(1)
                .setName(name)
                .setExternal(external)
                .setSources(InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_JOYSTICK)
                .build();
    }
}
