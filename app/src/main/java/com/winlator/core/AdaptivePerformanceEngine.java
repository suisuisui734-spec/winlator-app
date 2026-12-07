package com.winlator.core;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;

import androidx.preference.PreferenceManager;

import com.winlator.box64.Box64Preset;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Locale;

/**
 * Read-only hardware/thermal policy engine. It produces a launch-time plan;
 * it never writes CPU/GPU frequencies, voltage, affinity or thermal controls.
 */
public final class AdaptivePerformanceEngine {
    public enum Profile { PERFORMANCE, BALANCED, STABILITY }
    public enum GpuVendor { ADRENO, MALI, XCLIPSE, POWERVR, UNKNOWN }

    public static final class CpuTopology {
        public final int logicalCores;
        public final int onlineCores;
        public final int littleCores;
        public final int bigCores;
        CpuTopology(int logical,int online,int little,int big) {
            logicalCores=logical; onlineCores=online; littleCores=little; bigCores=big;
        }
    }

    public static final class HardwareSnapshot {
        public final String[] supportedAbis;
        public final int androidApi;
        public final long totalRamBytes, availableRamBytes;
        public final CpuTopology cpu;
        public final GpuVendor gpuVendor;
        public final String gpuRenderer, gpuDriverVersion;
        public final int thermalStatus;
        public final boolean lowMemory;
        public final long capturedAtElapsedMs;

        HardwareSnapshot(String[] abis,int api,long total,long available,CpuTopology cpu,
                         GpuVendor gpu,String renderer,String driver,int thermal,boolean low) {
            supportedAbis=abis; androidApi=api; totalRamBytes=total; availableRamBytes=available;
            this.cpu=cpu; gpuVendor=gpu; gpuRenderer=renderer; gpuDriverVersion=driver;
            thermalStatus=thermal; lowMemory=low; capturedAtElapsedMs=SystemClock.elapsedRealtime();
        }
    }

    public static final class PerformancePlan {
        public final Profile requestedProfile, effectiveProfile;
        public final String box64Preset;
        public final boolean deferRuntimeChanges;
        public final String reason;
        PerformancePlan(Profile requested,Profile effective,String preset,boolean defer,String reason) {
            requestedProfile=requested; effectiveProfile=effective; box64Preset=preset;
            deferRuntimeChanges=defer; this.reason=reason;
        }
    }

    private final Context appContext;
    private final SharedPreferences preferences;

    public AdaptivePerformanceEngine(Context context) {
        appContext=context.getApplicationContext();
        preferences=PreferenceManager.getDefaultSharedPreferences(appContext);
    }

    public HardwareSnapshot detectHardware() {
        ActivityManager.MemoryInfo memory=new ActivityManager.MemoryInfo();
        ActivityManager manager=(ActivityManager)appContext.getSystemService(Context.ACTIVITY_SERVICE);
        if(manager!=null) manager.getMemoryInfo(memory);
        String renderer=preferences.getString("gpu_renderer","");
        String vendor=preferences.getString("gpu_vendor","");
        String version=preferences.getString("gpu_version","");
        GpuVendor gpu=classifyGpu(vendor,renderer);
        PowerManager power=(PowerManager)appContext.getSystemService(Context.POWER_SERVICE);
        int thermal=Build.VERSION.SDK_INT>=29 && power!=null
                ? power.getCurrentThermalStatus() : PowerManager.THERMAL_STATUS_NONE;
        return new HardwareSnapshot(Build.SUPPORTED_ABIS.clone(),Build.VERSION.SDK_INT,
                memory.totalMem,memory.availMem,detectCpuTopology(),gpu,renderer,version,
                thermal,memory.lowMemory);
    }

    public PerformancePlan createPlan(Profile requested,HardwareSnapshot hardware) {
        if(requested==null || hardware==null) throw new IllegalArgumentException("Profile and hardware snapshot are required");
        Profile effective=requested;
        String reason="requested profile";
        double freeRatio=hardware.totalRamBytes>0
                ? (double)hardware.availableRamBytes/hardware.totalRamBytes : 0.0;
        if(hardware.thermalStatus>=PowerManager.THERMAL_STATUS_SEVERE) {
            effective=Profile.STABILITY; reason="severe thermal state";
        } else if(hardware.thermalStatus>=PowerManager.THERMAL_STATUS_MODERATE) {
            if(effective==Profile.PERFORMANCE) effective=Profile.BALANCED;
            reason="moderate thermal state";
        }
        if(hardware.lowMemory || freeRatio<0.10) {
            effective=Profile.STABILITY; reason="low memory pressure";
        } else if(freeRatio<0.20 && effective==Profile.PERFORMANCE) {
            effective=Profile.BALANCED; reason="available RAM below 20 percent";
        }
        String preset=effective==Profile.PERFORMANCE ? Box64Preset.PERFORMANCE
                : effective==Profile.STABILITY ? Box64Preset.STABILITY : Box64Preset.CONSERVATIVE;
        // Existing game sessions must not have their environment/preset mutated.
        boolean defer=RuntimeSessionGuard.isSessionActive();
        return new PerformancePlan(requested,effective,preset,defer,reason);
    }

    public void saveGameProfile(String gameKey,int containerId,Profile profile) {
        String key=gamePreferenceKey(gameKey,containerId);
        preferences.edit().putString(key,profile.name()).apply();
    }

    public Profile loadGameProfile(String gameKey,int containerId,Profile fallback) {
        String value=preferences.getString(gamePreferenceKey(gameKey,containerId),fallback.name());
        try { return Profile.valueOf(value); }
        catch(IllegalArgumentException e) { return fallback; }
    }

    private static String gamePreferenceKey(String gameKey,int containerId) {
        if(gameKey==null || gameKey.trim().isEmpty() || gameKey.length()>256 || containerId<0)
            throw new IllegalArgumentException("Invalid game/container identity");
        return "adaptive.profile."+containerId+"."+Integer.toHexString(gameKey.hashCode());
    }

    static GpuVendor classifyGpu(String vendor,String renderer) {
        String value=((vendor==null?"":vendor)+" "+(renderer==null?"":renderer)).toLowerCase(Locale.ROOT);
        if(value.contains("adreno") || value.contains("qualcomm")) return GpuVendor.ADRENO;
        if(value.contains("mali") || value.contains("arm")) return GpuVendor.MALI;
        if(value.contains("xclipse") || value.contains("samsung")) return GpuVendor.XCLIPSE;
        if(value.contains("powervr") || value.contains("imagination")) return GpuVendor.POWERVR;
        return GpuVendor.UNKNOWN;
    }

    private static CpuTopology detectCpuTopology() {
        int logical=Math.max(1,Runtime.getRuntime().availableProcessors());
        int online=countCpuList(new File("/sys/devices/system/cpu/online"));
        if(online<=0 || online>logical) online=logical;
        int little=0,big=0;
        File root=new File("/sys/devices/system/cpu");
        for(int i=0;i<logical;i++) {
            File capacity=new File(root,"cpu"+i+"/cpu_capacity");
            int value=readInt(capacity);
            if(value>0) { if(value<512) little++; else big++; }
        }
        if(little+big==0) little=online;
        return new CpuTopology(logical,online,little,big);
    }

    private static int countCpuList(File file) {
        try(BufferedReader reader=new BufferedReader(new FileReader(file))) {
            String line=reader.readLine();
            if(line==null) return 0;
            int count=0;
            for(String range:line.split(",")) {
                String[] bounds=range.trim().split("-");
                int start=Integer.parseInt(bounds[0]);
                int end=bounds.length>1?Integer.parseInt(bounds[1]):start;
                if(start<0 || end<start || end-start>1024) return 0;
                count+=end-start+1;
            }
            return count;
        } catch(Exception ignored) { return 0; }
    }

    private static int readInt(File file) {
        try(BufferedReader reader=new BufferedReader(new FileReader(file))) {
            return Integer.parseInt(reader.readLine().trim());
        } catch(Exception ignored) { return 0; }
    }
}
