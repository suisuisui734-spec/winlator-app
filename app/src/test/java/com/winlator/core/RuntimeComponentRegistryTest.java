package com.winlator.core;

import org.junit.Test;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import static org.junit.Assert.*;

public class RuntimeComponentRegistryTest {
    private static String digest(byte[] bytes) throws Exception {
        StringBuilder result=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes)) result.append(String.format("%02x",b&255));
        return result.toString();
    }

    private static String manifest(String id,String version,String packageName,String checksum,String dependencies) {
        return "{\"id\":\""+id+"\",\"name\":\""+id+"\",\"version\":\""+version+"\",\"type\":\"BOX64\",\"hostAbi\":\"arm64-v8a\",\"guestAbi\":\"x86_64\",\"package\":\""+packageName+"\",\"sha256\":\""+checksum+"\",\"dependencies\":"+dependencies+",\"gpuVendors\":[]}";
    }

    private static void installFixture(RuntimeComponentRegistry registry,File root,String id,String version,String deps) throws Exception {
        byte[] bytes=(id+version).getBytes(StandardCharsets.UTF_8);
        File packages=new File(root,"packages"); assertTrue(packages.mkdirs() || packages.isDirectory());
        String name=id+"-"+version+".tzst"; Files.write(new File(packages,name).toPath(),bytes);
        File installed=new File(new File(new File(root,"versions"),id),version);
        assertTrue(installed.mkdirs() || installed.isDirectory());
        registry.registerInstalled(manifest(id,version,name,digest(bytes),deps),installed,new String[]{"arm64-v8a"},"mali");
    }

    @Test public void activatesAndRollsBackWithoutDeletingVersions() throws Exception {
        File root=Files.createTempDirectory("component-registry").toFile();
        try {
            RuntimeComponentRegistry registry=new RuntimeComponentRegistry(root);
            installFixture(registry,root,"box64","0.4.4","[]");
            installFixture(registry,root,"box64","0.4.5","[]");
            registry.activate("box64","0.4.4");
            registry.activate("box64","0.4.5");
            assertEquals("0.4.5",registry.getActiveVersion("box64"));
            registry.rollback("box64");
            assertEquals("0.4.4",registry.getActiveVersion("box64"));
            assertTrue(new File(root,"versions/box64/0.4.5").isDirectory());
        } finally { FileUtils.delete(root); }
    }

    @Test public void rejectsMissingDependency() throws Exception {
        File root=Files.createTempDirectory("component-dependency").toFile();
        try {
            RuntimeComponentRegistry registry=new RuntimeComponentRegistry(root);
            installFixture(registry,root,"dxvk","2.4.1","[\"box64@0.4.4\"]");
            try { registry.activate("dxvk","2.4.1"); fail("dependency should be required"); }
            catch(java.io.IOException expected) { assertTrue(expected.getMessage().contains("dependencies")); }
        } finally { FileUtils.delete(root); }
    }

    @Test public void rejectsPackageChecksumMismatch() throws Exception {
        File root=Files.createTempDirectory("component-checksum").toFile();
        try {
            RuntimeComponentRegistry registry=new RuntimeComponentRegistry(root);
            byte[] bytes="payload".getBytes(StandardCharsets.UTF_8);
            File packages=new File(root,"packages"); assertTrue(packages.mkdirs());
            Files.write(new File(packages,"bad.tzst").toPath(),bytes);
            File installed=new File(root,"versions/box64/0.4.4"); assertTrue(installed.mkdirs());
            try {
                registry.registerInstalled(manifest("box64","0.4.4","bad.tzst",new String(new char[64]).replace('\0','0'),"[]"),
                        installed,new String[]{"arm64-v8a"},"mali");
                fail("checksum mismatch must fail");
            } catch(java.io.IOException expected) { assertTrue(expected.getMessage().contains("SHA-256")); }
        } finally { FileUtils.delete(root); }
    }
}
