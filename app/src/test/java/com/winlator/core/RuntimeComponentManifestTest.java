package com.winlator.core;

import org.json.JSONException;
import org.junit.Test;
import static org.junit.Assert.*;

public class RuntimeComponentManifestTest {
    private static String manifest(String type,String host,String guest) {
        return "{\"id\":\"box64\",\"name\":\"Box64\",\"version\":\"0.4.4\",\"type\":\""+type+"\",\"hostAbi\":\""+host+"\",\"guestAbi\":\""+guest+"\",\"package\":\"box64.tzst\",\"sha256\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"dependencies\":[],\"gpuVendors\":[]}";
    }

    @Test public void acceptsArm64HostAndX64Guest() throws Exception {
        RuntimeComponentManifest value=RuntimeComponentManifest.parse(manifest("BOX64","arm64-v8a","x86_64"));
        assertTrue(value.isAbiCompatible(new String[]{"arm64-v8a"}));
    }

    @Test public void rejectsArm32Host() throws Exception {
        RuntimeComponentManifest value=RuntimeComponentManifest.parse(manifest("BOX64","arm64-v8a","x86_64"));
        assertFalse(value.isAbiCompatible(new String[]{"armeabi-v7a"}));
    }

    @Test public void rejectsUnsupportedGuestAbi() throws Exception {
        try { RuntimeComponentManifest.parse(manifest("BOX64","arm64-v8a","arm64-v8a")); fail(); }
        catch(JSONException expected) { }
    }

    @Test public void enforcesGpuAllowList() throws Exception {
        String json=manifest("VULKAN_DRIVER","arm64-v8a","all").replace("\"gpuVendors\":[]","\"gpuVendors\":[\"adreno\"]");
        RuntimeComponentManifest value=RuntimeComponentManifest.parse(json);
        assertTrue(value.isGpuCompatible("adreno"));
        assertFalse(value.isGpuCompatible("mali"));
    }

    @Test public void rejectsInvalidChecksum() throws Exception {
        try { RuntimeComponentManifest.parse(manifest("BOX64","arm64-v8a","x86_64").replace("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","bad")); fail(); }
        catch(JSONException expected) { }
    }
}
