package com.astra.redmii2v;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.Debug;
import android.os.Process;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

final class DeviceReport {
    static String collect(Context context) {
        StringBuilder s = new StringBuilder();
        s.append("ASTRA DEVICE DIAGNOSTIC v1\n\n");
        s.append("MODEL: ").append(Build.MODEL).append("\n");
        s.append("DEVICE: ").append(Build.DEVICE).append("\n");
        s.append("MANUFACTURER: ").append(Build.MANUFACTURER).append("\n");
        s.append("BOARD: ").append(Build.BOARD).append("\n");
        s.append("HARDWARE: ").append(Build.HARDWARE).append("\n");
        s.append("SOC: ").append(Build.SOC_MODEL).append("\n");
        s.append("ANDROID: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        s.append("SUPPORTED_ABIS: ");
        for (String abi : Build.SUPPORTED_ABIS) s.append(abi).append(" ");
        s.append("\n");
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        ((ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mi);
        s.append("RAM_TOTAL_BYTES: ").append(mi.totalMem).append("\n");
        s.append("RAM_AVAILABLE_BYTES: ").append(mi.availMem).append("\n");
        s.append("LOW_MEMORY: ").append(mi.lowMemory).append("\n");
        Debug.MemoryInfo pss = new Debug.MemoryInfo();
        Debug.getMemoryInfo(pss);
        s.append("APP_PSS_KB: ").append(pss.getTotalPss()).append("\n");
        s.append("APP_PID: ").append(Process.myPid()).append("\n");
        s.append("\n--- /proc/meminfo ---\n");
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/meminfo"))) {
            String line; int lines = 0;
            while ((line = br.readLine()) != null && lines++ < 12) s.append(line).append("\n");
        } catch (IOException e) { s.append("meminfo error: ").append(e).append("\n"); }
        return s.toString();
    }
}
