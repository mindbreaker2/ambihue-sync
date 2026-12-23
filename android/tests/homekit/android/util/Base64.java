package android.util;
public final class Base64 {
 public static String encodeToString(byte[] data, int flags) { return java.util.Base64.getEncoder().encodeToString(data); }
 public static byte[] decode(String data, int flags) { return java.util.Base64.getDecoder().decode(data); }
}
