package ar.migue.chargerboot;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;

final class CatalogStore {
    static final String PREF="uad_catalog";
    static final long DAY=86400000L;
    static SharedPreferences prefs(Context ctx){return ctx.getSharedPreferences(PREF,Context.MODE_PRIVATE);}
    static int interval(Context ctx){int n=prefs(ctx).getInt("interval",7);return n==0||n==1||n==7||n==30?n:7;}
    static boolean due(Context ctx){
        int days=interval(ctx);
        return days>0 && (System.currentTimeMillis()-prefs(ctx).getLong("last_ok",0)>=days*DAY);
    }
    static String date(long ms){return ms==0?"nunca":new SimpleDateFormat("dd/MM/yyyy HH:mm",Locale.getDefault()).format(new Date(ms));}
    static AtomicFile file(Context ctx){return new AtomicFile(new File(ctx.getFilesDir(),"uad_catalog.json"));}
    static byte[] read(InputStream in) throws IOException{
        try(InputStream src=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[16384];int n,total=0;
            while((n=src.read(b))!=-1){total+=n;if(total>CatalogData.MAX_BYTES)throw new IOException("Catálogo demasiado grande");out.write(b,0,n);}
            return out.toByteArray();
        }
    }
    static final class Loaded {
        final CatalogData data; final boolean cached;
        Loaded(CatalogData d,boolean c){data=d;cached=c;}
    }
    static synchronized Loaded load(Context ctx) throws Exception{
        try{return new Loaded(CatalogData.parse(read(file(ctx).openRead())),true);}
        catch(Exception e){return new Loaded(CatalogData.parse(read(ctx.getAssets().open("uad/uad_lists.json"))),false);}
    }
    static final class Update {
        final boolean ok;final String message;
        Update(boolean ok,String m){this.ok=ok;message=m;}
    }
    // Only this fixed HTTPS URL is ever used; no redirects, no package names sent.
    static synchronized Update refresh(Context ctx,boolean force){
        SharedPreferences p=prefs(ctx);
        if(!force&&!due(ctx))return new Update(true,"Catálogo al día.");
        long now=System.currentTimeMillis();p.edit().putLong("last_attempt",now).apply();
        HttpURLConnection conn=null;
        try{
            Loaded active=load(ctx);
            conn=(HttpsURLConnection)new URL(CatalogData.UPSTREAM).openConnection();
            conn.setConnectTimeout(12000);conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(false);conn.setUseCaches(false);
            conn.setRequestProperty("Accept","application/json");
            conn.setRequestProperty("User-Agent","ChargerBoot/1.1.0");
            String etag=p.getString("etag","");
            if(active.cached&&!etag.isEmpty())conn.setRequestProperty("If-None-Match",etag);
            int code=conn.getResponseCode();
            if(code==304 && active.cached){
                p.edit().putLong("last_ok",System.currentTimeMillis()).putString("last_error","").apply();
                return new Update(true,"Sin cambios en GitHub.");
            }
            if(code!=200)throw new IOException("HTTP "+code);
            byte[] bytes=read(conn.getInputStream());
            CatalogData parsed=CatalogData.parse(bytes);
            AtomicFile target=file(ctx);FileOutputStream out=null;
            try{out=target.startWrite();out.write(bytes);target.finishWrite(out);out=null;}
            catch(Exception e){if(out!=null)target.failWrite(out);throw e;}
            p.edit().putLong("last_ok",System.currentTimeMillis()).putString("etag",conn.getHeaderField("ETag")==null?"":conn.getHeaderField("ETag")).putString("last_error","").apply();
            return new Update(true,"Catálogo actualizado: "+parsed.entries.size()+" paquetes.");
        }catch(Exception e){
            String msg=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
            p.edit().putString("last_error",msg).apply();
            return new Update(false,"No se pudo actualizar. Se conserva el catálogo válido anterior. "+msg);
        }finally{if(conn!=null)conn.disconnect();}
    }
}
