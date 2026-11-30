package com.winlator.cmod.core;

import android.content.Context;
import org.robolectric.RuntimeEnvironment;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import java.io.File;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = Fsr4NpuManagerTest.GpuShadow.class)
public class Fsr4NpuManagerTest {
    @org.robolectric.annotation.Implements(value = GPUInformation.class, isInAndroidSdk = false)
    public static class GpuShadow {
        @org.robolectric.annotation.Implementation protected static void __staticInitializer__() {}
        @org.robolectric.annotation.Implementation protected static String getRenderer(String driver, Context context) { return "Test GPU"; }
    }
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void shortcutInheritsAndOverridesContainerSettings() throws Exception {
        Container container = new Container(1);
        container.setRootDir(temporary.newFolder());
        assertEquals(Fsr4NpuManager.MODE_OFF, container.getFsr4NpuMode());
        container.setFsr4NpuMode(Fsr4NpuManager.MODE_DLSS);
        container.setFsr4NpuEngine(Fsr4NpuManager.BACKEND_FSR3_GPU);
        Shortcut shortcut = new Shortcut(container, temporary.newFile("game.desktop"));
        assertEquals(Fsr4NpuManager.MODE_DLSS, Fsr4NpuManager.resolveMode(container, shortcut));
        assertEquals(Fsr4NpuManager.BACKEND_FSR3_GPU, Fsr4NpuManager.resolveEngine(container, shortcut));
        shortcut.setFsr4NpuMode(Fsr4NpuManager.MODE_OFF);
        assertEquals(Fsr4NpuManager.MODE_OFF, Fsr4NpuManager.resolveMode(container, shortcut));
        assertEquals(Fsr4NpuManager.MODE_DLSS, container.getFsr4NpuMode());
        container.setFsr4Sharpness(999);
        assertEquals(100, container.getFsr4Sharpness());
    }

    @Test public void togglingSpoofAndTurningOffRestoresOriginalDlls() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        File prefix = temporary.newFolder();
        File sys32 = new File(prefix, "drive_c/windows/system32");
        assertTrue(sys32.mkdirs());
        File xess = new File(sys32, "libxess.dll");
        File nvapi = new File(sys32, "nvapi64.dll");
        Files.write(xess.toPath(), new byte[]{1, 2, 3});
        Files.write(nvapi.toPath(), new byte[]{4, 5, 6});
        Fsr4NpuManager.restoreNormalDevicePrefix(prefix);
        assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(xess.toPath()));
        Fsr4NpuManager.installBridgeDlls(context, prefix, false);
        assertArrayEquals(new byte[]{4, 5, 6}, Files.readAllBytes(nvapi.toPath()));
        Fsr4NpuManager.installBridgeDlls(context, prefix, true);
        assertTrue(nvapi.length() > 3);
        Fsr4NpuManager.installBridgeDlls(context, prefix, false);
        assertArrayEquals(new byte[]{4, 5, 6}, Files.readAllBytes(nvapi.toPath()));
        Fsr4NpuManager.installBridgeDlls(context, prefix, false);
        assertArrayEquals(new byte[]{4, 5, 6}, Files.readAllBytes(nvapi.toPath()));
        Fsr4NpuManager.restoreNormalDevicePrefix(prefix);
        assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(xess.toPath()));
        assertArrayEquals(new byte[]{4, 5, 6}, Files.readAllBytes(nvapi.toPath()));
        assertFalse(new File(sys32, "ffx_fsr3upscaler_x64.dll").exists());
    }
}
