package com.winlator.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Strict, immutable manifest for an externally managed Winlator component. */
public final class RuntimeComponentManifest {
    public enum Type { WINE, BOX64, VULKAN_DRIVER, OPENGL_DRIVER, DXVK, VKD3D, WINED3D, AUDIO }

    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");
    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]{0,63}");
    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}\\.(tzst|txz|wcp)");
    private static final Pattern SHA256 = Pattern.compile("(?i)[0-9a-f]{64}");

    public final String id, name, version, hostAbi, guestAbi, packageName, sha256;
    public final Type type;
    public final List<String> dependencies, gpuVendors;

    private RuntimeComponentManifest(String id, String name, String version, Type type,
                                     String hostAbi, String guestAbi, String packageName,
                                     String sha256, List<String> dependencies, List<String> gpuVendors) {
        this.id=id; this.name=name; this.version=version; this.type=type;
        this.hostAbi=hostAbi; this.guestAbi=guestAbi; this.packageName=packageName;
        this.sha256=sha256.toLowerCase(Locale.ROOT);
        this.dependencies=Collections.unmodifiableList(new ArrayList<>(dependencies));
        this.gpuVendors=Collections.unmodifiableList(new ArrayList<>(gpuVendors));
    }

    public static RuntimeComponentManifest parse(String json) throws JSONException {
        if (json == null || json.length() > 65536) throw new JSONException("Manifest is missing or too large");
        JSONObject object = new JSONObject(json);
        String id=required(object,"id"), name=required(object,"name"), version=required(object,"version");
        String typeName=required(object,"type").toUpperCase(Locale.ROOT);
        String hostAbi=required(object,"hostAbi"), guestAbi=required(object,"guestAbi");
        String packageName=required(object,"package"), sha=required(object,"sha256");
        if (!ID.matcher(id).matches() || !VERSION.matcher(version).matches() ||
                name.length() > 128 || !PACKAGE.matcher(packageName).matches() ||
                !SHA256.matcher(sha).matches()) throw new JSONException("Invalid manifest field");
        final Type type;
        try { type=Type.valueOf(typeName); }
        catch (IllegalArgumentException e) { throw new JSONException("Unsupported component type: "+typeName); }
        if (!validAbi(hostAbi) || !validAbi(guestAbi) || !validTypeAbi(type,hostAbi,guestAbi))
            throw new JSONException("Unsupported ABI declaration for component type");
        return new RuntimeComponentManifest(id,name,version,type,hostAbi,guestAbi,packageName,sha,
                readStringArray(object.optJSONArray("dependencies")),
                readStringArray(object.optJSONArray("gpuVendors")));
    }

    private static String required(JSONObject object, String key) throws JSONException {
        String value=object.optString(key,"").trim();
        if (value.isEmpty()) throw new JSONException("Missing manifest field: "+key);
        return value;
    }

    private static List<String> readStringArray(JSONArray array) throws JSONException {
        ArrayList<String> result=new ArrayList<>();
        if (array == null) return result;
        if (array.length()>64) throw new JSONException("Manifest array is too large");
        for (int i=0;i<array.length();i++) {
            String value=array.optString(i,"").trim();
            if (value.isEmpty() || value.length()>128 || result.contains(value))
                throw new JSONException("Invalid or duplicate manifest array item");
            result.add(value);
        }
        return result;
    }

    private static boolean validTypeAbi(Type type,String host,String guest) {
        switch(type) {
            case BOX64: return "arm64-v8a".equals(host) && "x86_64".equals(guest);
            case VULKAN_DRIVER:
            case OPENGL_DRIVER: return "arm64-v8a".equals(host) && "all".equals(guest);
            case WINE:
            case DXVK:
            case VKD3D:
            case WINED3D: return ("all".equals(host) || "arm64-v8a".equals(host)) && "x86_64".equals(guest);
            case AUDIO: return ("all".equals(host) || "arm64-v8a".equals(host)) && "all".equals(guest);
            default: return false;
        }
    }

    private static boolean validAbi(String abi) {
        return "all".equals(abi) || "arm64-v8a".equals(abi) || "x86_64".equals(abi);
    }

    public boolean isAbiCompatible(String[] deviceAbis) {
        boolean hostMatches="all".equals(hostAbi);
        if (!hostMatches && deviceAbis != null) {
            for (String abi : deviceAbis) if (hostAbi.equals(abi)) { hostMatches=true; break; }
        }
        // Winlator executes x86_64 Windows guests through Box64/WoW64.
        boolean guestMatches="all".equals(guestAbi) || "x86_64".equals(guestAbi);
        return hostMatches && guestMatches;
    }

    public boolean isGpuCompatible(String vendor) {
        return gpuVendors.isEmpty() || (vendor != null && gpuVendors.contains(vendor.toLowerCase(Locale.ROOT)));
    }

    public File resolvePackage(File packageDirectory) {
        if (packageDirectory == null) return null;
        try {
            File candidate=new File(packageDirectory,packageName);
            String base=packageDirectory.getCanonicalPath()+File.separator;
            return candidate.getCanonicalPath().startsWith(base) ? candidate : null;
        } catch (Exception e) { return null; }
    }
}
