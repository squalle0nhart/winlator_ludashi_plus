package com.winlator.cmod.contents;

import org.junit.Test;
import static org.junit.Assert.*;

public class ComponentSourceTest {
    @Test public void blankRestoresDefaultAndCustomHttpsIsTrimmed() {
        assertEquals(ContentsManager.REMOTE_PROFILES, ContentsManager.normalizeRemoteProfilesUrl(" "));
        assertEquals("https://example.com/catalog.json", ContentsManager.normalizeRemoteProfilesUrl(" https://example.com/catalog.json "));
    }
    @Test public void invalidSourcesAreRejected() {
        for (String url : new String[]{"http://example.com/catalog", "file:///tmp/catalog", "https:///catalog", "https://user:pass@example.com/catalog", "invalid"}) {
            assertThrows(IllegalArgumentException.class, () -> ContentsManager.normalizeRemoteProfilesUrl(url));
        }
    }
}
