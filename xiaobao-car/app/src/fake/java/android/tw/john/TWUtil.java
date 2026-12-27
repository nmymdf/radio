package android.tw.john;
import android.os.Handler; import android.util.Log;
/** 只給模擬車機測試：假的原廠收音機。正式版沒有這個檔 */
public class TWUtil {
    static int radio = 1, source = 1; Handler h;
    public TWUtil(int n) {}
    public int open(short[] ids) { Log.i("STUB", "TW open"); return 0; }
    public void start() {} public void stop() {} public void close() { Log.i("STUB", "TW close"); }
    public void addHandler(String s, Handler x) { h = x; } public void removeHandler(String s) { h = null; }
    public int write(int a, int b) { if (b == 255 && h != null) { if (a == 769) h.obtainMessage(769, radio, 0).sendToTarget(); if (a == 40448) h.obtainMessage(40448, source, 0).sendToTarget(); } return 0; }
    public int write(int a, int b, int c) { Log.i("STUB", "TW write " + a + "," + b + "," + c); if (a == 40465 && b == 192 && c == 129) { radio = 0; source = 0; } return 0; }
}
