package com.myquest.app;

import android.os.Debug;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public class SecurityUtils {

    // مفتاح التوقيع الخاص بخادمك (قم بتغييره بمفتاح سري خاص بك)
    private static final String HMAC_SECRET = "CHANGE_THIS_TO_YOUR_OWN_SECRET_KEY";

    /**
     * فحص وجود أدوات تصحيح أو حقن مثل Frida / Xposed / LSPosed / Substrate
     */
    public static boolean isSecurityTampered() {
        if (Debug.isDebuggerConnected() || Debug.waitingForDebugger()) {
            return true;
        }
        if (hasTracerPid()) {
            return true;
        }
        if (hasSuspiciousMaps()) {
            return true;
        }
        return hasSuspiciousStackTrace();
    }

    private static boolean hasTracerPid() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/status"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("TracerPid:")) {
                    String value = line.substring("TracerPid:".length()).trim();
                    if (!"0".equals(value)) {
                        return true;
                    }
                    break;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static boolean hasSuspiciousMaps() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/maps"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String lower = line.toLowerCase();
                if (lower.contains("frida") || lower.contains("xposed")
                        || lower.contains("lsposed") || lower.contains("substrate")) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static boolean hasSuspiciousStackTrace() {
        try {
            throw new Exception("stack_check");
        } catch (Exception e) {
            for (StackTraceElement el : e.getStackTrace()) {
                String cls = el.getClassName().toLowerCase();
                if (cls.contains("de.robv.android.xposed") || cls.contains("com.saurik.substrate")) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * حساب بصمة SHA-256 لملف (للتأكد من سلامة حزمة الواجهة)
     */
    public static String sha256File(File file) {
        if (file == null || !file.exists()) return "assets-default";
        try (FileInputStream fis = new FileInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[4096];
            int len;
            while ((len = fis.read(buf)) != -1) {
                md.update(buf, 0, len);
            }
            return bytesToHex(md.digest());
        } catch (Exception e) {
            return "error";
        }
    }

    /**
     * إنشاء توقيع HmacSHA256 لطلبات الـ API
     */
    public static String signRequest(String timestamp, String url, String body) {
        try {
            String payload = timestamp + "|" + url + "|" + (body == null ? "" : body);
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec keySpec = new SecretKeySpec(HMAC_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(keySpec);
            return bytesToHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return "";
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
