package ar.migue.chargerboot;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.*;

final class DebloatRoot {
    static class Reply{
        final int code; final String out;
        Reply(int c,String s){code=c;out=s;}
        String field(String name){String v="";for(String l:out.split("\\r?\\n"))if(l.startsWith(name+"="))v=l.substring(name.length()+1).trim();return v;}
        boolean ok(String result){return code==0&&result.equals(field("RESULT"));}
        String error(){String s=field("ERROR");return s.isEmpty()?"Operación no confirmada (código "+code+").":s;}
    }
    static Reply run(Context context,String action,String pkg,String previous){
        if(!Arrays.asList("scan","inspect","disable","restore").contains(action))return new Reply(1,"ERROR=Acción inválida");
        if(!"scan".equals(action)&&!CatalogData.validPackage(pkg))return new Reply(1,"ERROR=Paquete inválido");
        if(("disable".equals(action)||"restore".equals(action))&&!"0".equals(previous)&&!"1".equals(previous))return new Reply(1,"ERROR=Estado inválido");
        try{
            byte[] script=CatalogStore.read(context.getAssets().open("debloat.sh"));
            String command="/system/bin/sh -s -- "+action+(!"scan".equals(action)?" "+pkg:"")+(!previous.isEmpty()?" "+previous:"");
            Process process=new ProcessBuilder("su","-c",command).redirectErrorStream(true).start();
            ByteArrayOutputStream result=new ByteArrayOutputStream();
            Thread read=new Thread(()->{try(InputStream in=process.getInputStream()){
                byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)synchronized(result){if(result.size()<512*1024)result.write(b,0,Math.min(n,512*1024-result.size()));}
            }catch(IOException ignored){}},"debloat-read");
            read.setDaemon(true);read.start();
            Thread write=new Thread(()->{try(OutputStream out=process.getOutputStream()){out.write(script);out.flush();}catch(IOException ignored){}},"debloat-write");
            write.setDaemon(true);write.start();
            if(!process.waitFor(60,TimeUnit.SECONDS)){
                process.destroy();
                return new Reply(124,"ERROR=Tiempo agotado. El estado puede haber cambiado. Actualizá el escaneo; se conserva el registro de restauración.");
            }
            read.join(3000);
            synchronized(result){return new Reply(process.exitValue(),new String(result.toByteArray(),StandardCharsets.UTF_8));}
        }catch(Exception e){return new Reply(1,"ERROR="+e.getClass().getSimpleName()+": "+e.getMessage());}
    }
}
