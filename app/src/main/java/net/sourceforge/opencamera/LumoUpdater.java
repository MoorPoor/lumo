package net.sourceforge.opencamera;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.preference.PreferenceManager;
import android.provider.Settings;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import org.json.JSONObject;
import org.json.JSONArray;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

/** Direct updates from this project's public GitHub releases. No silent installation. */
public final class LumoUpdater {
    private static final String API="https://api.github.com/repos/MoorPoor/lumo/releases/latest";
    private static final String ASSET="LUMO.apk";
    private static final AtomicBoolean busy=new AtomicBoolean();
    private static boolean checked;
    private static final long MAX_BYTES=100L*1024*1024;
    private LumoUpdater(){}
    public static void checkAtStartup(MainActivity a) {
        if(checked||a.isCameraInBackground()||!PreferenceManager.getDefaultSharedPreferences(a).getBoolean("lumo_update_auto",true))return;
        if(!Intent.ACTION_MAIN.equals(a.getIntent().getAction()))return;
        checked=true;
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->{
            if(!a.isAppPaused()&&!a.isFinishing())check(a,false);
        },2500);
    }
    private static HttpURLConnection connect(String address) throws Exception {
        URL url=new URL(address);
        if(!"https".equals(url.getProtocol()))throw new IOException("HTTPS required");
        HttpURLConnection c=(HttpURLConnection)url.openConnection();
        c.setConnectTimeout(12000);c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent","LUMO-Android");
        return c;
    }
    private static String read(String address,int limit) throws Exception {
        HttpURLConnection c=connect(address);
        try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[4096];int n;
            while((n=in.read(buf))!=-1){if(out.size()+n>limit)throw new IOException("Response too large");out.write(buf,0,n);}
            return out.toString("UTF-8");
        }finally{c.disconnect();}
    }
    private static long version(PackageInfo p){return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;}
    private static boolean visible(MainActivity a){return !a.isFinishing()&&!a.isDestroyed()&&!a.isAppPaused();}
    private static void message(MainActivity a,String s){a.runOnUiThread(()->{if(visible(a))Toast.makeText(a,s,Toast.LENGTH_LONG).show();});}
    public static void check(MainActivity a,boolean manual){
        if(!busy.compareAndSet(false,true)){if(manual)message(a,a.getString(R.string.lumo_update_busy));return;}
        if(manual)message(a,a.getString(R.string.lumo_update_busy));
        new Thread(()->{
            try{
                JSONObject release=new JSONObject(read(API,512*1024));
                if(release.optBoolean("draft")||release.optBoolean("prerelease"))throw new IOException("Not a stable release");
                JSONArray assets=release.getJSONArray("assets");
                String apk=null,metadata=null;
                for(int i=0;i<assets.length();i++){
                    JSONObject asset=assets.getJSONObject(i);
                    if(ASSET.equals(asset.optString("name")))apk=asset.getString("browser_download_url");
                    if("update.json".equals(asset.optString("name")))metadata=asset.getString("browser_download_url");
                }
                if(apk==null||metadata==null)throw new IOException("Release assets missing");
                String prefix="https://github.com/MoorPoor/lumo/releases/download/";
                if(!apk.startsWith(prefix)||!metadata.startsWith(prefix))throw new IOException("Invalid asset URL");
                JSONObject info=new JSONObject(read(metadata,16384));
                long code=info.getLong("versionCode");
                String name=info.getString("versionName"), hash=info.getString("sha256");
                if(!hash.matches("[a-fA-F0-9]{64}"))throw new IOException("Invalid checksum");
                PackageInfo installed=a.getPackageManager().getPackageInfo(a.getPackageName(),0);
                if(code<=version(installed)){if(manual)message(a,a.getString(R.string.lumo_update_current));return;}
                final String download=apk;
                a.runOnUiThread(()->{
                    if(!visible(a)||(!manual&&(a.isCameraInBackground()||a.getPreview().isTakingPhoto()||a.getPreview().isVideoRecording())))return;
                    new AlertDialog.Builder(a).setTitle(a.getString(R.string.lumo_update_available,name))
                      .setMessage(R.string.lumo_update_prompt)
                      .setPositiveButton(R.string.lumo_update_install,(d,w)->download(a,download,hash,code))
                      .setNegativeButton(android.R.string.cancel,null).show();
                });
            }catch(Exception e){if(manual)message(a,a.getString(R.string.lumo_update_error));}
            finally{busy.set(false);}
        },"lumo-update-check").start();
    }
    private static void download(MainActivity a,String url,String hash,long code){
        if(!busy.compareAndSet(false,true))return;
        message(a,a.getString(R.string.lumo_update_downloading));
        new Thread(()->{
            File dir=new File(a.getCacheDir(),"lumo-updates"),file=new File(dir,ASSET);
            try{
                if(!dir.exists()&&!dir.mkdirs())throw new IOException("Cache directory");
                HttpURLConnection c=connect(url);
                MessageDigest digest=MessageDigest.getInstance("SHA-256");
                long total=0;
                try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(file)){
                    byte[] b=new byte[65536];int n;
                    while((n=in.read(b))!=-1){total+=n;if(total>MAX_BYTES)throw new IOException("APK too large");digest.update(b,0,n);out.write(b,0,n);}
                }finally{c.disconnect();}
                StringBuilder hex=new StringBuilder();for(byte b:digest.digest())hex.append(String.format(java.util.Locale.US,"%02x",b&255));
                if(!hash.equalsIgnoreCase(hex.toString()))throw new IOException("Checksum mismatch");
                PackageManager pm=a.getPackageManager();
                int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
                PackageInfo incoming=pm.getPackageArchiveInfo(file.getAbsolutePath(),flags);
                PackageInfo current=pm.getPackageInfo(a.getPackageName(),flags);
                if(incoming==null||!a.getPackageName().equals(incoming.packageName)||version(incoming)!=code||code<=version(current))
                    throw new IOException("Unexpected APK package or version");
                boolean signed;
                if(Build.VERSION.SDK_INT>=28)signed=incoming.signingInfo!=null&&current.signingInfo!=null&&Arrays.equals(incoming.signingInfo.getApkContentsSigners(),current.signingInfo.getApkContentsSigners());
                else signed=Arrays.equals(incoming.signatures,current.signatures);
                if(!signed){file.delete();message(a,a.getString(R.string.lumo_update_signature));return;}
                a.runOnUiThread(()->{if(visible(a))install(a,file);});
            }catch(Exception e){file.delete();message(a,a.getString(R.string.lumo_update_error));}
            finally{busy.set(false);}
        },"lumo-update-download").start();
    }
    private static void install(MainActivity a,File file){
        if(Build.VERSION.SDK_INT>=26&&!a.getPackageManager().canRequestPackageInstalls()){
            new AlertDialog.Builder(a).setTitle(R.string.lumo_update_permission)
              .setMessage(R.string.lumo_update_permission_explain)
              .setPositiveButton(android.R.string.ok,(d,w)->{
                  try{a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));}
                  catch(Exception e){message(a,a.getString(R.string.lumo_update_error));}
              }).setNegativeButton(android.R.string.cancel,null).show();
            return;
        }
        try{
            Uri uri=FileProvider.getUriForFile(a,a.getPackageName()+".updates",file);
            Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
               .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(intent);
        }catch(Exception e){message(a,a.getString(R.string.lumo_update_error));}
    }
}
