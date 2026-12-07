package com.winlator.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Registry for immutable external component versions.
 *
 * Payload extraction is deliberately delegated to the existing type-specific
 * Winlator installers. This class validates package identity, ABI and
 * dependencies, then atomically switches the active-version index.
 */
public final class RuntimeComponentRegistry {
    private static final int BUFFER_SIZE=32768;
    private final File root, packages, versions, manifests, stateFile;

    public RuntimeComponentRegistry(File root) {
        if (root==null) throw new IllegalArgumentException("Component root is required");
        this.root=root;
        this.packages=new File(root,"packages");
        this.versions=new File(root,"versions");
        this.manifests=new File(root,"manifests");
        this.stateFile=new File(root,"active-components.json");
    }

    /** Validates and registers a version only after its type-specific installer completed. */
    public synchronized void registerInstalled(String manifestJson, File installedDirectory,
                                               String[] deviceAbis, String gpuVendor) throws IOException {
        final RuntimeComponentManifest manifest;
        try { manifest=RuntimeComponentManifest.parse(manifestJson); }
        catch (JSONException e) { throw new IOException("Invalid component manifest",e); }
        if (!manifest.isAbiCompatible(deviceAbis)) throw new IOException("Component ABI is incompatible with this device");
        if (!manifest.isGpuCompatible(gpuVendor)) throw new IOException("Component does not support this GPU vendor");
        File packageFile=manifest.resolvePackage(packages);
        if (packageFile==null || !packageFile.isFile() || !sha256Matches(packageFile,manifest.sha256))
            throw new IOException("Component package is missing or SHA-256 verification failed");
        File expected=new File(new File(versions,manifest.id),manifest.version);
        if (!isSameOrChild(expected,installedDirectory) || !installedDirectory.isDirectory() ||
                FileUtils.isSymlink(installedDirectory))
            throw new IOException("Installed component directory is outside its version store");
        ensureDirectory(manifests);
        File target=new File(manifests,manifest.id+"-"+manifest.version+".json");
        writeAtomically(target,manifestJson.getBytes("UTF-8"));
    }

    public synchronized void activate(String id, String version) throws IOException {
        RuntimeComponentManifest manifest=readManifest(id,version);
        File installed=new File(new File(versions,id),version);
        if (!installed.isDirectory() || FileUtils.isSymlink(installed))
            throw new IOException("Requested component version is not installed");
        if (!validateDependencies(manifest,readState().getJSONObject("active")))
            throw new IOException("Component dependencies are not satisfied");
        if (!RuntimeSessionGuard.tryBeginMaintenance())
            throw new IOException("Close running games before activating a runtime component");
        try {
            JSONObject state=readState();
            JSONObject active=state.getJSONObject("active");
            JSONObject previous=state.getJSONObject("previous");
            String old=active.optString(id,"");
            if (!old.isEmpty() && !old.equals(version)) previous.put(id,old);
            active.put(id,version);
            writeState(state);
        } catch (JSONException e) {
            throw new IOException("Unable to update component registry",e);
        } finally {
            RuntimeSessionGuard.endMaintenance();
        }
    }

    /** Restores the last active version; old payloads are never deleted by rollback. */
    public synchronized void rollback(String id) throws IOException {
        if (!id.matches("[a-z0-9][a-z0-9._-]{0,63}")) throw new IOException("Invalid component id");
        if (!RuntimeSessionGuard.tryBeginMaintenance())
            throw new IOException("Close running games before rolling back a runtime component");
        try {
            JSONObject state=readState(), active=state.getJSONObject("active"), previous=state.getJSONObject("previous");
            String version=previous.optString(id,"");
            if (version.isEmpty()) throw new IOException("No previous version is available");
            RuntimeComponentManifest manifest=readManifest(id,version);
            if (!new File(new File(versions,id),version).isDirectory())
                throw new IOException("Previous component payload is missing");
            JSONObject candidate=new JSONObject(active.toString());
            candidate.put(id,version);
            if (!validateDependencies(manifest,candidate)) throw new IOException("Previous version dependencies are not satisfied");
            String current=active.optString(id,"");
            active.put(id,version);
            if (current.isEmpty()) previous.remove(id); else previous.put(id,current);
            writeState(state);
        } catch (JSONException e) {
            throw new IOException("Unable to rollback component",e);
        } finally {
            RuntimeSessionGuard.endMaintenance();
        }
    }

    public synchronized String getActiveVersion(String id) throws IOException {
        return readState().getJSONObject("active").optString(id,"");
    }

    private RuntimeComponentManifest readManifest(String id,String version) throws IOException {
        if (id==null || !id.matches("[a-z0-9][a-z0-9._-]{0,63}") ||
                version==null || !version.matches("[A-Za-z0-9][A-Za-z0-9._+-]{0,63}"))
            throw new IOException("Invalid component identity");
        File file=new File(manifests,id+"-"+version+".json");
        try (InputStream in=new FileInputStream(file)) {
            byte[] data=new byte[(int)Math.min(file.length(),65536)];
            int offset=0,count;
            while(offset<data.length && (count=in.read(data,offset,data.length-offset))>0) offset+=count;
            if(offset!=data.length) throw new IOException("Incomplete component manifest");
            return RuntimeComponentManifest.parse(new String(data,"UTF-8"));
        } catch (JSONException e) { throw new IOException("Invalid stored manifest",e); }
    }

    private static boolean validateDependencies(RuntimeComponentManifest manifest, JSONObject active) {
        for(String dependency:manifest.dependencies) {
            int separator=dependency.lastIndexOf('@');
            if(separator<=0 || separator==dependency.length()-1) return false;
            String id=dependency.substring(0,separator), version=dependency.substring(separator+1);
            if(!version.equals(active.optString(id,""))) return false;
        }
        return true;
    }

    private JSONObject readState() throws IOException {
        if(!stateFile.isFile()) return emptyState();
        try (InputStream in=new FileInputStream(stateFile)) {
            byte[] data=new byte[(int)Math.min(stateFile.length(),65536)];
            int offset=0,count;
            while(offset<data.length && (count=in.read(data,offset,data.length-offset))>0) offset+=count;
            if(offset!=data.length) throw new IOException("Incomplete component state");
            JSONObject state=new JSONObject(new String(data,"UTF-8"));
            if(!(state.opt("active") instanceof JSONObject) || !(state.opt("previous") instanceof JSONObject))
                throw new IOException("Invalid component state schema");
            return state;
        } catch (JSONException e) { throw new IOException("Corrupt component state",e); }
    }

    private static JSONObject emptyState() throws IOException {
        try { return new JSONObject().put("schemaVersion",1).put("active",new JSONObject()).put("previous",new JSONObject()); }
        catch(JSONException e) { throw new IOException(e); }
    }

    private void writeState(JSONObject state) throws IOException {
        writeAtomically(stateFile,state.toString().getBytes("UTF-8"));
    }

    private static void writeAtomically(File destination, byte[] bytes) throws IOException {
        ensureDirectory(destination.getParentFile());
        File temp=new File(destination.getParentFile(),destination.getName()+".tmp");
        File backup=new File(destination.getParentFile(),destination.getName()+".bak");
        try(FileOutputStream out=new FileOutputStream(temp)) { out.write(bytes); out.getFD().sync(); }
        if(backup.exists() && !backup.delete()) throw new IOException("Unable to clear stale backup");
        if(destination.exists() && !destination.renameTo(backup)) throw new IOException("Unable to preserve previous registry state");
        if(!temp.renameTo(destination)) {
            if(backup.exists()) backup.renameTo(destination);
            throw new IOException("Unable to commit component registry state");
        }
        if(backup.exists()) backup.delete();
    }

    private static boolean sha256Matches(File file,String expected) throws IOException {
        try(InputStream in=new FileInputStream(file)) {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            byte[] buffer=new byte[BUFFER_SIZE]; int count;
            while((count=in.read(buffer))!=-1) digest.update(buffer,0,count);
            StringBuilder actual=new StringBuilder(64);
            for(byte value:digest.digest()) actual.append(String.format("%02x",value&255));
            return actual.toString().equalsIgnoreCase(expected);
        } catch(java.security.NoSuchAlgorithmException e) { throw new IOException("SHA-256 unavailable",e); }
    }

    private static boolean isSameOrChild(File parent,File child) throws IOException {
        if(parent==null || child==null) return false;
        String p=parent.getCanonicalPath(), c=child.getCanonicalPath();
        return c.equals(p) || c.startsWith(p+File.separator);
    }

    private static void ensureDirectory(File directory) throws IOException {
        if(directory==null) throw new IOException("Missing directory");
        if(!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Unable to create "+directory);
        if(FileUtils.isSymlink(directory) || !directory.isDirectory()) throw new IOException("Unsafe directory "+directory);
    }
}
