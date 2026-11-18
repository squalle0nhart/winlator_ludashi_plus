package com.winlator.cmod.winhandler;

import android.hardware.input.InputManager;
import com.winlator.cmod.XServerDisplayActivity;
import com.winlator.cmod.inputcontrols.ExternalController;
import com.winlator.cmod.widget.InputControlsView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.rules.TemporaryFolder;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.Map;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class ControllerReconnectTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void deviceAdditionCreatesEventFileBeforeFirstButtonPress() throws Exception {
        WinHandler handler = handler();
        try {
            ExternalController controller = discover(handler, 10);
            listener(handler).onInputDeviceAdded(10);
            assertTrue(new File(temporary.getRoot(), "event0").isFile());
            controller.state.setPressed(ExternalController.IDX_BUTTON_A, true);
            handler.sendGamepadState(controller);
            assertEquals(3 * 24, new File(temporary.getRoot(), "event0").length());
        } finally {
            handler.closeFakeInputWriter();
        }
    }

    @Test public void disconnectNeutralizesAndReconnectWritesToExistingReader() throws Exception {
        WinHandler handler = handler();
        File file = new File(temporary.getRoot(), "event0");
        try {
            ExternalController first = discover(handler, 10);
            listener(handler).onInputDeviceAdded(10);
            try (RandomAccessFile reader = new RandomAccessFile(file, "r")) {
                first.state.setPressed(ExternalController.IDX_BUTTON_A, true);
                handler.sendGamepadState(first);
                listener(handler).onInputDeviceRemoved(10);
                assertTrue(file.isFile());
                assertEquals(6 * 24, reader.length()); // Press and neutral release.
                ExternalController reconnected = discover(handler, 20);
                listener(handler).onInputDeviceAdded(20);
                reconnected.state.setPressed(ExternalController.IDX_BUTTON_A, true);
                handler.sendGamepadState(reconnected);
                assertEquals(9 * 24, reader.length());
                assertEquals(reader.length(), file.length());
            }
        } finally {
            handler.closeFakeInputWriter();
        }
        assertFalse(file.exists());
    }

    @Test public void gyroWritesWithoutEarlyGamepadRegistration() throws Exception {
        WinHandler handler = handler();
        try {
            handler.sendGyroStick(true, 0.5f, -0.5f);
            File file = new File(temporary.getRoot(), "event0");
            assertTrue(file.isFile());
            assertTrue(file.length() > 0);
            long beforeReset = file.length();
            handler.clearGyroStick();
            assertTrue(file.length() > beforeReset);
        } finally {
            handler.closeFakeInputWriter();
        }
    }

    private WinHandler handler() {
        XServerDisplayActivity activity = Robolectric.buildActivity(XServerDisplayActivity.class).get();
        ReflectionHelpers.setField(activity, "inputControlsView", new InputControlsView(activity));
        WinHandler handler = new WinHandler(activity);
        ReflectionHelpers.setField(handler, "fakeInputBasePath", temporary.getRoot().getPath());
        return handler;
    }

    private ExternalController discover(WinHandler handler, int deviceId) {
        ExternalController controller = new ExternalController();
        ReflectionHelpers.setField(controller, "deviceId", deviceId);
        Map<Integer, ExternalController> controllers = ReflectionHelpers.getField(handler, "controllers");
        controllers.put(deviceId, controller);
        return controller;
    }

    private InputManager.InputDeviceListener listener(WinHandler handler) {
        return ReflectionHelpers.getField(handler, "inputDeviceListener");
    }
}
