package android.content;
public class Context {
    public java.io.File dir;
    public Context getApplicationContext() { return this; }
    public java.io.File getCacheDir() { return dir; }
}
