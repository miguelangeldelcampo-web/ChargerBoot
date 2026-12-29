package ar.migue.chargerboot;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {
    private final int BG = Color.rgb(9,13,18), PANEL = Color.rgb(20,29,39), TEXT = Color.rgb(241,245,249),
            SUB = Color.rgb(160,177,191), GREEN = Color.rgb(119,220,176), AMBER = Color.rgb(255,195,113),
            RED = Color.rgb(255,151,151);
    private TextView state, detail, report, testInfo, device, battery;
    private Button diagnose, enable, disable, copy, share, test, success, failure;
    private ProgressBar progress;
    private LinearLayout root;
    private SharedPreferences prefs;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private boolean busy=false, ready=false, installed=false, removeReady=false, conflict=false;
    private String lastReport="", bootId="", previousBootId="";
    private static final String FILE = "diagnostico.txt";

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs=getSharedPreferences("charger", MODE_PRIVATE);
        previousBootId=prefs.getString("test_boot_id","");
        lastReport=prefs.getString("last_report","");
        setContentView(build());
        CatalogUpdateJob.schedule(this);
        showBattery();
        renderState("Sin comprobar", "Ejecutá el diagnóstico para verificar root y compatibilidad.", SUB);
        updateButtons();
    }

    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private GradientDrawable background(int color, int radius) {
        GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d;
    }
    private TextView text(String s, int size, int color, boolean bold){
        TextView t=new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color);
        t.setLineSpacing(dp(2),1f); if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD); return t;
    }
    private void add(LinearLayout col, View v, int top) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(top); col.addView(v,lp);
    }
    private LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout panel(){
        LinearLayout p=column(); p.setPadding(dp(16),dp(16),dp(16),dp(16));p.setBackground(background(PANEL,18));return p;
    }
    private Button button(String label, int color, int foreground){
        Button b=new Button(this); b.setText(label); b.setTextColor(foreground); b.setTextSize(14);
        b.setAllCaps(false); b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        b.setPadding(dp(10),dp(10),dp(10),dp(10)); b.setMinHeight(dp(48)); b.setMinimumHeight(dp(48));
        b.setBackground(background(color,12)); return b;
    }
    private void section(LinearLayout p, String title, String subtitle){
        add(p,text(title,18,TEXT,true),0); if(!subtitle.isEmpty())add(p,text(subtitle,13,SUB,false),4);
    }
    private View build(){
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        root=column();root.setBackgroundColor(BG);root.setPadding(dp(18),dp(22),dp(18),dp(30));scroll.addView(root);
        add(root,text("CHARGER BOOT",12,GREEN,true),0);
        add(root,text("Encendido automático",29,TEXT,true),5);
        add(root,text("Samsung Galaxy A10 · Android 11 · root",14,SUB,false),5);
        LinearLayout status=panel();
        state=text("Sin comprobar",21,SUB,true);add(status,state,0);
        detail=text("",14,TEXT,false);add(status,detail,7);
        device=text(Build.MANUFACTURER+" "+Build.MODEL+" · Android "+Build.VERSION.RELEASE,13,SUB,false);add(status,device,12);
        battery=text("",13,SUB,false);add(status,battery,3);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);progress.setVisibility(View.GONE);add(status,progress,12);
        add(root,status,18);
        LinearLayout debloatPanel=panel();section(debloatPanel,"Debloat de Android","Deshabilitá software preinstalado usando el catálogo UAD.");
        Button debloat=button("Abrir Debloat",Color.rgb(41,81,67),TEXT);
        debloat.setOnClickListener(v->startActivity(new Intent(this,DebloatActivity.class)));
        add(debloatPanel,debloat,12);add(root,debloatPanel,12);

        LinearLayout controls=panel();section(controls,"Configuración","Primero verificá el equipo y luego aplicá o retirá la regla.");
        diagnose=button("Ejecutar diagnóstico root",GREEN,BG);add(controls,diagnose,14);
        enable=button("Activar encendido al cargar",Color.rgb(41,81,67),TEXT);add(controls,enable,9);
        disable=button("Desactivar y restaurar",Color.rgb(76,44,48),TEXT);add(controls,disable,9);
        add(controls,text("Método: regla independiente de init. No reemplaza lpm ni modifica el bootloader. No desactiva SELinux ni AVB.",12,SUB,false),12);
        add(root,controls,12);

        LinearLayout validation=panel();section(validation,"Prueba en el teléfono","La comprobación de archivos no demuestra que Android arranque desde apagado.");
        testInfo=text(prefs.getString("test_result","Sin prueba física registrada."),13,TEXT,false);add(validation,testInfo,10);
        test=button("Preparar prueba física",Color.rgb(44,58,72),TEXT);add(validation,test,12);
        success=button("Registrar que encendió",Color.rgb(41,81,67),TEXT);add(validation,success,8);
        failure=button("Registrar que no encendió",Color.rgb(76,44,48),TEXT);add(validation,failure,8);
        add(root,validation,12);

        LinearLayout logs=panel(); section(logs,"Informe de diagnóstico","Guardado localmente. Podés copiarlo o compartirlo para revisión.");
        report=text(lastReport.isEmpty()?"Aún no hay informe.":lastReport,12,SUB,false);
        report.setTypeface(Typeface.MONOSPACE);report.setTextIsSelectable(true);add(logs,report,10);
        copy=button("Copiar informe",Color.rgb(44,58,72),TEXT);add(logs,copy,12);
        share=button("Compartir informe",Color.rgb(44,58,72),TEXT);add(logs,share,8);
        add(root,logs,12);
        add(root,text("Precaución: prepará una copia del firmware y acceso a recovery. La prueba inicial requiere 40% de batería. La regla no implementa un umbral de batería durante el arranque.",12,AMBER,false),16);
        TextView version=text("v1.1.0 · Catálogo UAD actualizable",12,SUB,false);version.setGravity(Gravity.CENTER);add(root,version,16);

        diagnose.setOnClickListener(v->run("diagnose"));
        enable.setOnClickListener(v->confirmEnable());
        disable.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Retirar la regla")
                .setMessage("Solo se eliminará el archivo creado por Charger Boot si coincide exactamente. No se alterará ningún archivo original.").setNegativeButton("Cancelar",null).setPositiveButton("Restaurar",(d,w)->run("disable")).show());
        test.setOnClickListener(v->prepareTest());
        success.setOnClickListener(v->recordTest(true));
        failure.setOnClickListener(v->recordTest(false));
        copy.setOnClickListener(v->{((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Charger Boot",lastReport));Toast.makeText(this,"Informe copiado",Toast.LENGTH_SHORT).show();});
        share.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_SEND);i.setType("text/plain");i.putExtra(Intent.EXTRA_SUBJECT,"Diagnóstico Charger Boot");i.putExtra(Intent.EXTRA_TEXT,lastReport);startActivity(Intent.createChooser(i,"Compartir diagnóstico"));});
        return scroll;
    }

    private Intent batteryIntent(){return registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));}
    private int batteryPercent(){
        Intent i=batteryIntent(); if(i==null)return -1;
        int level=i.getIntExtra(BatteryManager.EXTRA_LEVEL,-1), scale=i.getIntExtra(BatteryManager.EXTRA_SCALE,-1);
        return level<0||scale<=0?-1:level*100/scale;
    }
    private void showBattery(){
        Intent i=batteryIntent();int pct=batteryPercent();
        if(battery!=null)battery.setText("Batería: "+(pct<0?"desconocida":pct+"%")+" · "+(i!=null&&i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0?"con alimentación":"sin alimentación"));
    }
    @Override protected void onResume(){super.onResume();if(root!=null)showBattery();}
    private void renderState(String title,String message,int color){state.setText(title);state.setTextColor(color);detail.setText(message);}
    private void updateButtons(){
        diagnose.setEnabled(!busy);enable.setEnabled(!busy&&ready&&!installed&&!conflict);
        disable.setEnabled(!busy&&installed&&removeReady);test.setEnabled(!busy&&installed&&!conflict&&bootId.length()>0);
        boolean canRecord=!busy&&prefs.getBoolean("test_pending",false);
        success.setEnabled(canRecord);failure.setEnabled(canRecord);
        copy.setEnabled(!lastReport.isEmpty());share.setEnabled(!lastReport.isEmpty());
        Button[] bs={diagnose,enable,disable,test,success,failure,copy,share};
        for(Button b:bs)b.setAlpha(b.isEnabled()?1f:.40f);
        progress.setVisibility(busy?View.VISIBLE:View.GONE);
    }
    private void confirmEnable(){
        if(batteryPercent()<40){new AlertDialog.Builder(this).setTitle("Batería insuficiente").setMessage("Cargá el teléfono hasta al menos 40% antes de modificar y probar el arranque.").setPositiveButton("Entendido",null).show();return;}
        new AlertDialog.Builder(this).setTitle("Activar regla de arranque")
          .setMessage("Se intentará agregar un archivo al sistema físico. Puede ser necesario remontar la partición y puede afectar el arranque. Confirmá que tenés respaldo del firmware y sabés entrar a recovery.\n\nNo hay garantía de compatibilidad con tu firmware Samsung ni protección de porcentaje durante el arranque.")
          .setNegativeButton("Cancelar",null).setPositiveButton("Tengo respaldo; activar",(d,w)->run("enable")).show();
    }
    private void prepareTest(){
        Intent i=batteryIntent();
        if(batteryPercent()<40 || i==null || i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0){
            new AlertDialog.Builder(this).setTitle("Preparar el equipo").setMessage("Para probar, desconectá el cargador y asegurate de tener 40% o más de batería.").setPositiveButton("Entendido",null).show();return;}
        new AlertDialog.Builder(this).setTitle("Prueba de encendido")
          .setMessage("1. Apagá el teléfono desde el menú de Android, sin cable.\n2. Esperá 20 segundos.\n3. Conectá el cargador sin tocar encendido.\n4. Esperá hasta 2 minutos. Si solo muestra la batería, encendelo manualmente.\n5. Volvé a abrir Charger Boot, ejecutá diagnóstico y registrá el resultado.")
          .setNegativeButton("Cancelar",null).setPositiveButton("Preparar",(d,w)->{
              previousBootId=bootId;
              String s="Prueba pendiente: apagá y conectá el cargador siguiendo los pasos.";
              prefs.edit().putBoolean("test_pending",true).putString("test_boot_id",bootId).putString("test_result",s).apply();
              testInfo.setText(s);updateButtons();
          }).show();
    }
    private void recordTest(boolean passed){
        if(bootId.isEmpty()||bootId.equals(previousBootId)){
            new AlertDialog.Builder(this).setTitle("Falta comprobar el nuevo arranque").setMessage("Ejecutá el diagnóstico después de encender el teléfono. La app debe detectar un identificador de arranque diferente.").setPositiveButton("Aceptar",null).show();return;
        }
        String s=(passed?"Encendido automático confirmado por el usuario.":"El equipo no encendió automáticamente (resultado informado).")+" "+stamp();
        prefs.edit().putBoolean("test_pending",false).putString("test_result",s).apply();testInfo.setText(s);
        lastReport+="\nPRUEBA_FISICA="+s;saveReport();updateButtons();
        if(!passed&&installed) new AlertDialog.Builder(this).setTitle("Prueba no superada").setMessage("Recomendamos desactivar la regla y compartir el informe para analizar el firmware antes de intentar otro método.").setPositiveButton("Entendido",null).show();
    }

    private static String stamp(){return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z",Locale.getDefault()).format(new Date());}
    private void saveReport(){
        prefs.edit().putString("last_report",lastReport).apply();
        try(FileOutputStream out=openFileOutput(FILE,MODE_PRIVATE)){out.write(lastReport.getBytes(StandardCharsets.UTF_8));}catch(Exception ignored){}
        report.setText(lastReport);
    }

    private static class Result{String out;int code;Result(String o,int c){out=o;code=c;}}
    private byte[] loadScript() throws Exception{
        try(InputStream in=getAssets().open("control.sh");ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);return out.toByteArray();
        }
    }
    private Result rootCall(String action,boolean master) throws Exception{
        if(!action.equals("diagnose")&&!action.equals("enable")&&!action.equals("disable"))throw new IllegalArgumentException();
        byte[] script=loadScript();
        String cmd="/system/bin/sh -s -- "+action;
        ProcessBuilder pb=master?new ProcessBuilder("su","-mm","-c",cmd):new ProcessBuilder("su","-c",cmd);
        pb.redirectErrorStream(true);
        Process process=pb.start(); ByteArrayOutputStream buf=new ByteArrayOutputStream();
        Thread read=new Thread(()->{
            try(InputStream in=process.getInputStream()){
                byte[] b=new byte[2048];int n;while((n=in.read(b))!=-1){
                    synchronized(buf){if(buf.size()<262144)buf.write(b,0,Math.min(n,262144-buf.size()));}
                }
            }catch(Exception ignored){}
        },"root-log"); read.setDaemon(true);read.start();
        Thread write=new Thread(()->{
            try(OutputStream out=process.getOutputStream()){out.write(script);out.flush();}catch(Exception ignored){}
        },"root-input");
        write.setDaemon(true);write.start();
        if(!process.waitFor(90,TimeUnit.SECONDS)){
            // Do not forcefully terminate a possibly running transaction; report uncertain status.
            if(action.equals("diagnose"))process.destroy();
            return new Result("ERROR=Tiempo agotado. Revisá root y repetí diagnóstico; no repitas una escritura sin confirmar el estado.",124);
        }
        read.join(3000);
        synchronized(buf){return new Result(new String(buf.toByteArray(),StandardCharsets.UTF_8),process.exitValue());}
    }
    private static String field(String output,String name){
        String found="";
        for(String line:output.split("\\r?\\n")){
            if(line.startsWith(name+"="))found=line.substring(name.length()+1).trim();
        }
        return found;
    }
    private void run(String action){
        if(busy)return;busy=true;updateButtons();
        renderState("Comprobando…","Esperá y concedé root si aparece la solicitud.",SUB);
        worker.execute(()->{
            Result first;Result after=null;boolean master=false;
            try {
                // Determine namespace with a read-only command before a mutation.
                Result probe=rootCall("diagnose",false);
                if("0".equals(field(probe.out,"GLOBAL_NS")) && "1".equals(field(probe.out,"ROOT"))){
                    Result alt=rootCall("diagnose",true);
                    if("1".equals(field(alt.out,"GLOBAL_NS"))){probe=alt;master=true;}
                    else probe=new Result(probe.out+"\n--- Intento Magisk mount master ---\n"+alt.out,alt.code);
                }
                if(action.equals("diagnose"))first=probe;
                else if(probe.code!=0||!"1".equals(field(probe.out,"ROOT"))||
                        !"1".equals(field(probe.out,action.equals("enable")?"READY":"REMOVE_READY"))){
                    first=new Result(probe.out+"\nERROR=La comprobación previa impide escribir.",1);
                } else {
                    first=rootCall(action,master);
                    if(first.code!=124)after=rootCall("diagnose",master);
                }
            }catch(Exception e){first=new Result("ERROR="+e.getClass().getSimpleName()+": "+e.getMessage(),1);}
            Result f=first,a=after;
            runOnUiThread(()->applyResult(action,f,a));
        });
    }
    private void applyResult(String action,Result result,Result after){
        if(isFinishing()||isDestroyed())return;
        String output=after!=null?after.out:result.out;
        lastReport="CHARGER BOOT 1.1.0 | "+stamp()+"\nACCIÓN="+action+"\nEXIT_CODE="+result.code+"\n"
          +result.out+(after==null?"":"\n--- Verificación posterior (exit "+after.code+") ---\n"+after.out)
          +"\nPRUEBA_FISICA="+prefs.getString("test_result","Sin prueba física registrada.");
        saveReport();
        boolean parsedRoot="1".equals(field(output,"ROOT"));ready=parsedRoot&&"1".equals(field(output,"READY"));
        installed="1".equals(field(output,"INSTALLED"));conflict="conflict".equals(field(output,"INSTALLED"));
        removeReady=parsedRoot&&"1".equals(field(output,"REMOVE_READY"));
        bootId=field(output,"BOOT_ID");
        if(prefs.getBoolean("test_pending",false)&&!bootId.isEmpty()&&!bootId.equals(previousBootId)){
            testInfo.setText("Se detectó otro arranque. Indicá si encendió automáticamente o si usaste el botón.");
        }
        if(result.code!=0||(after!=null&&after.code!=0)){
            ready=false;removeReady=false;
            // Allow a fresh read-only diagnosis; no repeat of an uncertain write.
            renderState("Revisión necesaria",field(result.out,"ERROR").isEmpty()?"Revisá el informe antes de repetir la operación.":field(result.out,"ERROR"),RED);
        }else if(!parsedRoot)renderState("Root no disponible","Concedé acceso root en Magisk y repetí el diagnóstico.",RED);
        else if(conflict)renderState("Archivo en conflicto","Se encontró una regla diferente; no se tocará.",RED);
        else if(installed)renderState("Regla instalada","La configuración está escrita. Falta confirmar el encendido con una prueba física.",GREEN);
        else if(ready)renderState("Candidato compatible","Las comprobaciones estáticas pasaron. El remount y el arranque real aún no están verificados.",GREEN);
        else renderState("Modificación bloqueada","El firmware o la partición no permiten aplicar este método de manera prudente. Consultá los BLOCK del informe.",AMBER);
        busy=false;showBattery();updateButtons();
    }
}
