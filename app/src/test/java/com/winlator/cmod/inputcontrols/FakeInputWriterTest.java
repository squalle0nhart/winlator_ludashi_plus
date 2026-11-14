package com.winlator.cmod.inputcontrols;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.rules.TemporaryFolder;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class FakeInputWriterTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void fullStateAndResetFitAndEndWithSync() throws Exception {
        FakeInputWriter writer = new FakeInputWriter(temporary.getRoot().getPath(), 0);
        GamepadState state = new GamepadState();
        for (int i = 0; i < 10; i++) state.setPressed(i, true);
        state.thumbLX = state.thumbLY = state.thumbRX = state.thumbRY = 1;
        state.triggerL = state.triggerR = 1;
        state.dpad[0] = state.dpad[1] = true;
        File file = new File(temporary.getRoot(), "event0");
        try {
            writer.writeGamepadState(state);
            assertEquals(29 * 24, file.length());
            writer.writeGamepadState(state);
            assertEquals(29 * 24, file.length());
            writer.reset();
            assertEquals(2 * 29 * 24, file.length());
            ByteBuffer events = ByteBuffer.wrap(Files.readAllBytes(file.toPath())).order(ByteOrder.LITTLE_ENDIAN);
            for (int packet = 1; packet <= 2; packet++) {
                int sync = packet * 29 * 24 - 24;
                assertEquals(FakeInputWriter.EV_SYN, events.getShort(sync + 16));
                assertEquals(FakeInputWriter.SYN_REPORT, events.getShort(sync + 18));
            }
        } finally {
            writer.close();
        }
    }
}
