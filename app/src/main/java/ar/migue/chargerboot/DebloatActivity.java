package ar.migue.chargerboot;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DebloatActivity extends Activity {
    private static final int BG=0xff090d12,PANEL=0xff141d27,TEXT=0xfff1f5f9,SUB=0xffa0b1bf,GREEN=0xff77dcb0,AMBER=0xffffc371,RED=0xffff9797;
    private static final int MAX_BATCH=20;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private CatalogData catalog;
    private boolean cached,scanned,busy,rolesOk;
    private final Map<String,DevicePkg> device=new TreeMap<>();
    private final Set<String> allEnabled=new HashSet<>();
    private final LinkedHashSet<String> selected=new LinkedHashSet<>();
    private final List<DevicePkg> rows=new ArrayList<>();
    private final Map<String,String> names=new HashMap<>();
    private TextView info,counts,status;
    private EditText search;
    private Spinner filter;
    private Button scan,refresh,settings,apply,selectAll,restore;
    private ProgressBar progress;
    private ListView list;
    private PkgAdapter adapter;
    private SharedPreferences journal,log;
    private static class DevicePkg{
        final String id;final boolean enabled,protectedPkg;
        DevicePkg(String id,boolean e,boolean p){this.id=id;enabled=e;protectedPkg=p;}
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        journal=getSharedPreferences("debloat_journal",MODE_PRIVATE);log=getSharedPreferences("debloat_log",MODE_PRIVATE);
        setContentView(build());CatalogUpdateJob.schedule(this);loadInitial();
    }
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private GradientDrawable bg(int c,int r){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(r));return d;}
    private TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private void add(LinearLayout l,View v,int margin){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(margin);l.addView(v,p);}
    private Button button(String s,int color,int tc){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextColor(tc);b.setTextSize(13);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);b.setMinHeight(dp(42));b.setPadding(dp(5),dp(7),dp(5),dp(7));b.setBackground(bg(color,10));return b;}
    private LinearLayout pair(Button a,Button b){LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.HORIZONTAL);LinearLayout.LayoutParams x=new LinearLayout.LayoutParams(0,-2,1);x.rightMargin=dp(6);r.addView(a,x);r.addView(b,new LinearLayout.LayoutParams(0,-2,1));return r;}
    private View build(){
        LinearLayout screen=col();screen.setPadding(dp(14),dp(12),dp(14),dp(10));screen.setBackgroundColor(BG);
        LinearLayout titleRow=new LinearLayout(this);titleRow.setGravity(Gravity.CENTER_VERTICAL);
        Button back=button("‹",PANEL,TEXT);back.setContentDescription("Volver");titleRow.addView(back,new LinearLayout.LayoutParams(dp(42),dp(42)));back.setOnClickListener(v->onBackPressed());
        TextView title=text("Debloat de Android",24,TEXT,true);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);tp.leftMargin=dp(10);titleRow.addView(title,tp);
        screen.addView(titleRow);
        info=text("Cargando catálogo UAD…",12,SUB,false);add(screen,info,8);
        refresh=button("Actualizar catálogo",PANEL,TEXT);settings=button("Frecuencia / historial",PANEL,TEXT);add(screen,pair(refresh,settings),8);
        scan=button("Escanear aplicaciones root",GREEN,BG);add(screen,scan,8);
        status=text("Se muestran apps del sistema del usuario 0. Solo se deshabilitan las recomendadas que superan las comprobaciones.",12,SUB,false);status.setMaxLines(3);add(screen,status,7);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);progress.setVisibility(View.GONE);add(screen,progress,3);
        search=new EditText(this);search.setSingleLine(true);search.setTextColor(TEXT);search.setTextSize(14);search.setHintTextColor(SUB);search.setHint("Buscar nombre o paquete");search.setPadding(dp(12),dp(7),dp(12),dp(7));search.setBackground(bg(PANEL,10));add(screen,search,8);
        filter=new Spinner(this);String[] filters={"Recomendados activos","Todos los conocidos","Avanzados","Expertos","Inseguros","Deshabilitados","Restaurables (por esta app)","Sin clasificación"};
        ArrayAdapter<String> fa=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,filters);fa.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);filter.setAdapter(fa);add(screen,filter,3);
        counts=text("Sin escaneo",12,SUB,false);add(screen,counts,5);
        list=new ListView(this);list.setDivider(null);list.setDividerHeight(dp(4));list.setClipToPadding(false);adapter=new PkgAdapter();list.setAdapter(adapter);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,0,1);lp.topMargin=dp(5);screen.addView(list,lp);
        selectAll=button("Seleccionar visibles (máx. 20)",PANEL,TEXT);restore=button("Restaurar…",PANEL,TEXT);add(screen,pair(selectAll,restore),6);
        apply=button("Deshabilitar selección",Color.rgb(41,81,67),TEXT);add(screen,apply,6);
        scan.setOnClickListener(v->scanPackages());refresh.setOnClickListener(v->updateCatalog(true));settings.setOnClickListener(v->showSettings());
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int c){refreshRows();}public void afterTextChanged(Editable e){}});
        filter.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> p,View v,int pos,long i){refreshRows();}public void onNothingSelected(AdapterView<?> p){}});
        selectAll.setOnClickListener(v->{for(DevicePkg p:rows){if(selected.size()>=MAX_BATCH)break;if(canSelect(p))selected.add(p.id);}refreshRows();});
        apply.setOnClickListener(v->confirmDisable());
        restore.setOnClickListener(v->showRestore());
        return screen;
    }
    private void ui(Runnable r){runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())r.run();});}
    private void setBusy(boolean b,String message){busy=b;status.setText(message);progress.setVisibility(b?View.VISIBLE:View.GONE);buttons();}
    private void buttons(){
        scan.setEnabled(!busy&&catalog!=null);refresh.setEnabled(!busy);settings.setEnabled(!busy);filter.setEnabled(!busy);search.setEnabled(!busy);
        apply.setEnabled(!busy&&scanned&&rolesOk&&!selected.isEmpty());selectAll.setEnabled(!busy&&scanned&&rolesOk);
        restore.setEnabled(!busy&&!journal.getAll().isEmpty());
        apply.setText("Deshabilitar selección ("+selected.size()+")");
        for(Button b:new Button[]{scan,refresh,settings,apply,selectAll,restore})b.setAlpha(b.isEnabled()?1f:.45f);
        if(adapter!=null)adapter.notifyDataSetChanged();
    }
    private void catalogInfo(){
        SharedPreferences p=CatalogStore.prefs(this);int days=CatalogStore.interval(this);
        info.setText("UAD · "+(catalog==null?"sin catálogo":catalog.entries.size()+" paquetes · "+(cached?"caché GitHub":"incluido 29/12/2026"))+
                "\nÚltima consulta exitosa: "+CatalogStore.date(p.getLong("last_ok",0))+" · "+(days==0?"manual":days+" día(s)"));
    }
    private void loadInitial(){
        setBusy(true,"Cargando catálogo incluido…");
        worker.execute(()->{try{CatalogStore.Loaded l=CatalogStore.load(this);ui(()->{
            catalog=l.data;cached=l.cached;catalogInfo();setBusy(false,"Catálogo listo. Ejecutá el escaneo root.");
            if(CatalogStore.due(this))updateCatalog(false);
        });}catch(Exception e){ui(()->setBusy(false,"No se pudo cargar el catálogo: "+e.getMessage()));}});
    }
    private void updateCatalog(boolean force){
        if(busy)return;setBusy(true,"Consultando GitHub por HTTPS. No se modifica ninguna aplicación.");
        worker.execute(()->{
            CatalogStore.Update result=CatalogStore.refresh(this,force);
            try{CatalogStore.Loaded l=CatalogStore.load(this);ui(()->{
                catalog=l.data;cached=l.cached;catalogInfo();selected.clear();refreshRows();setBusy(false,result.message);
            });}catch(Exception e){ui(()->setBusy(false,result.message+" "+e.getMessage()));}
        });
    }
    private String label(String pkg){
        if(names.containsKey(pkg))return names.get(pkg);
        String l=pkg;
        try{ApplicationInfo a=getPackageManager().getApplicationInfo(pkg,PackageManager.MATCH_DISABLED_COMPONENTS);l=getPackageManager().getApplicationLabel(a).toString();}catch(Exception ignored){}
        names.put(pkg,l);return l;
    }
    private static Map<String,DevicePkg> parseScan(DebloatRoot.Reply r){
        Map<String,DevicePkg> m=new TreeMap<>();
        for(String l:r.out.split("\\r?\\n"))if(l.startsWith("PKG|")){
            String[] a=l.split("\\|",-1);if(a.length==4&&CatalogData.validPackage(a[1])&&(a[2].equals("enabled")||a[2].equals("disabled")))m.put(a[1],new DevicePkg(a[1],a[2].equals("enabled"),a[3].equals("1")));
        }return m;
    }
    private void scanPackages(){
        if(busy)return;setBusy(true,"Solicitando root y enumerando apps del sistema…");
        worker.execute(()->{DebloatRoot.Reply r=DebloatRoot.run(this,"scan","","");Map<String,DevicePkg> data=parseScan(r);ui(()->applyScan(r,data,""));});
    }
    private void applyScan(DebloatRoot.Reply r,Map<String,DevicePkg> m,String prefix){
        device.clear();allEnabled.clear();selected.clear();
        scanned=r.ok("scanned")&&!m.isEmpty();rolesOk=scanned&&"1".equals(r.field("ROLES_OK"));
        if(scanned){device.putAll(m);allEnabled.addAll(parseActive(r));}
        refreshRows();
        setBusy(false,prefix+(scanned?(device.size()+" apps del sistema detectadas. "+(rolesOk?"Seleccioná aplicaciones recomendadas.":"No se identificaron launcher/teclado; escritura bloqueada.")):r.error()));
    }
    private static Set<String> parseActive(DebloatRoot.Reply r){
        Set<String> s=new HashSet<>();
        for(String l:r.out.split("\\r?\\n"))if(l.startsWith("ACTIVE|")){String p=l.substring(7);if(CatalogData.validPackage(p))s.add(p);}
        return s;
    }
    private Set<String> enabledSet(){return allEnabled;}
    private boolean hasJournal(String p){return journal.contains(p);}
    private boolean canSelect(DevicePkg p){
        if(catalog==null||!scanned||!rolesOk||!p.enabled||p.protectedPkg||hasJournal(p.id))return false;
        CatalogData.Entry e=catalog.entries.get(p.id);
        return e!=null&&e.recommended()&&catalog.activeDependents(p.id,enabledSet()).isEmpty();
    }
    private void refreshRows(){
        if(adapter==null||search==null||filter==null)return;
        rows.clear();String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);int f=filter.getSelectedItemPosition();
        Set<String> valid=new HashSet<>();
        for(DevicePkg p:device.values()){
            CatalogData.Entry e=catalog==null?null:catalog.entries.get(p.id);
            if(canSelect(p))valid.add(p.id);
            boolean match=false;
            switch(f){
                case 0: match=e!=null&&e.recommended()&&p.enabled;break;
                case 1: match=e!=null;break;
                case 2: match=e!=null&&e.risk.equals("Advanced");break;
                case 3: match=e!=null&&e.risk.equals("Expert");break;
                case 4: match=e!=null&&e.risk.equals("Unsafe");break;
                case 5: match=!p.enabled;break;
                case 6: match=hasJournal(p.id);break;
                case 7: match=e==null||!CatalogData.KNOWN_RISKS.contains(e.risk);break;
            }
            if(match&&(q.isEmpty()||p.id.toLowerCase(Locale.ROOT).contains(q)||label(p.id).toLowerCase(Locale.ROOT).contains(q)))rows.add(p);
        }
        selected.retainAll(valid);
        rows.sort(Comparator.comparing(p->label(p.id).toLowerCase(Locale.ROOT)));
        counts.setText(rows.size()+" visibles · "+selected.size()+" seleccionadas · "+journal.getAll().size()+" registradas");
        buttons();
    }
    private String risk(CatalogData.Entry e){
        if(e==null)return "Sin clasificación";
        switch(e.risk){case "Recommended":return "Recomendado";case "Advanced":return "Avanzado";case "Expert":return "Experto";case "Unsafe":return "Inseguro";default:return "Riesgo desconocido";}
    }
    private String blockedReason(DevicePkg p){
        if(!p.enabled)return "Deshabilitado";
        if(hasJournal(p.id))return "Registrado para restauración";
        if(p.protectedPkg)return "Protegido por la app";
        CatalogData.Entry e=catalog==null?null:catalog.entries.get(p.id);
        if(e==null||!e.recommended())return "Solo consulta";
        if(!rolesOk)return "Roles activos sin confirmar";
        if(!catalog.activeDependents(p.id,enabledSet()).isEmpty())return "Dependencia activa";
        return "Habilitado · seleccionable";
    }
    private void details(DevicePkg p){
        CatalogData.Entry e=catalog==null?null:catalog.entries.get(p.id);
        String s=p.id+"\n"+risk(e)+" · "+blockedReason(p);
        if(e!=null){
            s+="\nGrupo UAD: "+e.group+"\n\nDescripción original (UAD, inglés):\n"+e.description;
            if(!e.dependencies.isEmpty())s+="\n\nDepende de: "+e.dependencies;
            if(!e.neededBy.isEmpty())s+="\n\nRequerido por: "+e.neededBy;
            Set<String> d=catalog.activeDependents(p.id,enabledSet());if(!d.isEmpty())s+="\nDependientes activos: "+d;
        }
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle(label(p.id)).setMessage(s).setPositiveButton("Cerrar",null);
        if(!busy&&canSelect(p))dialog.setNeutralButton(selected.contains(p.id)?"Quitar selección":"Seleccionar",(a,b)->toggle(p,!selected.contains(p.id)));
        dialog.show();
    }
    private void toggle(DevicePkg p,boolean check){
        if(busy||!canSelect(p))return;
        if(check){if(selected.size()>=MAX_BATCH){Toast.makeText(this,"Máximo 20 por operación",Toast.LENGTH_SHORT).show();}else selected.add(p.id);}else selected.remove(p.id);
        refreshRows();
    }
    private class PkgAdapter extends BaseAdapter{
        public int getCount(){return rows.size();}public Object getItem(int i){return rows.get(i);}public long getItemId(int i){return i;}
        public View getView(int i,View old,ViewGroup parent){
            DevicePkg p=rows.get(i);CatalogData.Entry e=catalog==null?null:catalog.entries.get(p.id);
            LinearLayout row=new LinearLayout(DebloatActivity.this);row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(8),dp(9),dp(8),dp(9));row.setBackground(bg(PANEL,12));
            CheckBox cb=new CheckBox(DebloatActivity.this);cb.setChecked(selected.contains(p.id));cb.setEnabled(!busy&&canSelect(p));cb.setContentDescription("Seleccionar "+p.id);row.addView(cb,new LinearLayout.LayoutParams(dp(40),-2));
            LinearLayout body=col();body.addView(text(label(p.id),15,TEXT,true));add(body,text(p.id,11,SUB,false),2);
            int c=e!=null&&e.recommended()?GREEN:e!=null&&e.risk.equals("Unsafe")?RED:AMBER;
            add(body,text(risk(e)+" · "+blockedReason(p),11,c,false),3);row.addView(body,new LinearLayout.LayoutParams(0,-2,1));
            TextView more=text("›",24,SUB,false);row.addView(more);body.setOnClickListener(v->details(p));more.setOnClickListener(v->details(p));
            cb.setOnCheckedChangeListener((v,b)->toggle(p,b));return row;
        }
    }
    private void confirmDisable(){
        if(busy||selected.isEmpty())return;List<String> batch=new ArrayList<>(selected);
        StringBuilder msg=new StringBuilder("Se deshabilitarán apps del sistema para el usuario 0, sin borrar sus datos ni APK. No es garantía de seguridad: pueden dejar de funcionar otras funciones.\n\n");
        for(String p:batch)msg.append("• ").append(label(p)).append("\n");
        msg.append("\nSe guardará su estado previo. Confirmá que tenés respaldo y acceso a root.");
        new AlertDialog.Builder(this).setTitle("Deshabilitar "+batch.size()+" aplicaciones").setMessage(msg.toString()).setNegativeButton("Cancelar",null).setPositiveButton("Deshabilitar",(d,w)->perform(batch,false)).show();
    }
    private void showRestore(){
        Map<String,?> all=journal.getAll();if(all.isEmpty())return;
        List<String> ids=new ArrayList<>();for(String p:all.keySet())if(CatalogData.validPackage(p))ids.add(p);Collections.sort(ids);
        String[] display=new String[ids.size()];boolean[] checks=new boolean[ids.size()];
        for(int i=0;i<ids.size();i++)display[i]=label(ids.get(i))+"\n"+ids.get(i);
        new AlertDialog.Builder(this).setTitle("Restaurar estado original").setMultiChoiceItems(display,checks,(d,i,b)->checks[i]=b)
          .setNegativeButton("Cancelar",null).setPositiveButton("Restaurar",(d,w)->{List<String> batch=new ArrayList<>();for(int i=0;i<ids.size();i++)if(checks[i])batch.add(ids.get(i));if(!batch.isEmpty())perform(batch,true);}).show();
    }
    private void appendLog(String entry){
        String old=log.getString("history","");
        String next=CatalogStore.date(System.currentTimeMillis())+" "+entry+"\n"+old;
        if(next.length()>20000)next=next.substring(0,20000);
        log.edit().putString("history",next).commit();
    }
    private void perform(List<String> batch,boolean restoring){
        if(busy)return;setBusy(true,restoring?"Restaurando estado registrado…":"Aplicando cambios reversibles…");
        worker.execute(()->{
            int ok=0,fail=0;StringBuilder errors=new StringBuilder();
            try{
                for(String pkg:batch){
                    DebloatRoot.Reply result;
                    if(restoring){
                        String prior=journal.getString(pkg,"");if(!"0".equals(prior)&&!"1".equals(prior)){fail++;continue;}
                        result=DebloatRoot.run(this,"restore",pkg,prior);
                        if(result.ok("restored")||result.ok("already_restored")){
                            if(journal.edit().remove(pkg).commit())ok++;else{fail++;errors.append(pkg).append(": no se pudo limpiar el registro.\n");}
                            appendLog("Restaurado: "+pkg);
                        }else{fail++;errors.append(pkg).append(": ").append(result.error()).append("\n");appendLog("Restauración no confirmada: "+pkg+" "+result.error());}
                    }else{
                        CatalogData fresh=CatalogStore.load(this).data;
                        CatalogData.Entry e=fresh.entries.get(pkg);
                        DebloatRoot.Reply sweep=DebloatRoot.run(this,"scan","","");
                        Map<String,DevicePkg> actual=parseScan(sweep);
                        Set<String> enabled=parseActive(sweep);
                        DevicePkg local=actual.get(pkg);
                        if(!sweep.ok("scanned")||!"1".equals(sweep.field("ROLES_OK"))||e==null||!e.recommended()||local==null||!local.enabled||local.protectedPkg||journal.contains(pkg)||!fresh.activeDependents(pkg,enabled).isEmpty()){
                            fail++;errors.append(pkg).append(": no pasó la comprobación previa.\n");continue;
                        }
                        DebloatRoot.Reply inspected=DebloatRoot.run(this,"inspect",pkg,"");
                        String prior=inspected.field("STATE");
                        if(!inspected.ok("inspected")||(!"0".equals(prior)&&!"1".equals(prior))){fail++;errors.append(pkg).append(": ").append(inspected.error()).append("\n");continue;}
                        // Synchronous write-ahead journal; retained if mutation is uncertain.
                        if(!journal.edit().putString(pkg,prior).commit()){fail++;errors.append(pkg).append(": no se guardó respaldo; no se cambió.\n");continue;}
                        result=DebloatRoot.run(this,"disable",pkg,prior);
                        if(result.ok("disabled")){ok++;appendLog("Deshabilitado: "+pkg+" (estado original "+prior+")");}
                        else{fail++;errors.append(pkg).append(": ").append(result.error()).append("\n");appendLog("Deshabilitación no confirmada: "+pkg+"; registro retenido. "+result.error());}
                    }
                    if(result.code==124){errors.append("Operación incierta; el lote se detuvo.\n");break;}
                }
            }catch(Exception ex){fail++;errors.append(ex.getMessage()).append("\n");}
            DebloatRoot.Reply r=DebloatRoot.run(this,"scan","","");Map<String,DevicePkg> after=parseScan(r);
            int done=ok,bad=fail;String error=errors.toString();
            ui(()->{
                applyScan(r,after,done+" confirmadas, "+bad+" con error. ");
                new AlertDialog.Builder(this).setTitle(restoring?"Resultado de restauración":"Resultado de debloat")
                    .setMessage(done+" operaciones verificadas; "+bad+" con error.\n"+(error.isEmpty()?"Se actualizó el escaneo.":error)).setPositiveButton("Aceptar",null).show();
            });
        });
    }
    private void showSettings(){
        String[] options={"Cada día","Cada 7 días","Cada 30 días","Solo manual"};
        int days=CatalogStore.interval(this),index=days==1?0:days==7?1:days==30?2:3;
        new AlertDialog.Builder(this).setTitle("Actualización del catálogo").setSingleChoiceItems(options,index,(d,i)->{
            int[] vals={1,7,30,0};CatalogStore.prefs(this).edit().putInt("interval",vals[i]).apply();CatalogUpdateJob.schedule(this);catalogInfo();d.dismiss();
        }).setNeutralButton("Historial / fuente",(d,w)->showHistory()).setNegativeButton("Cerrar",null).show();
    }
    private void showHistory(){
        String history=log.getString("history","Sin cambios registrados.");
        String error=CatalogStore.prefs(this).getString("last_error","");
        String message="Registro de restauración (paquete=estado previo): "+journal.getAll()+"\n\nUniversal Android Debloater Next Generation (GPL-3.0).\n"+CatalogData.UPSTREAM+"\nÚltimo error de actualización: "+(error.isEmpty()?"ninguno":error)+"\n\n"+history;
        new AlertDialog.Builder(this).setTitle("Historial / fuente").setMessage(message).setPositiveButton("Cerrar",null)
            .setNeutralButton("Copiar",(d,w)->{((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Debloat",message));Toast.makeText(this,"Copiado",Toast.LENGTH_SHORT).show();}).show();
    }
    @Override public void onBackPressed(){if(busy){Toast.makeText(this,"Esperá a que termine la operación.",Toast.LENGTH_SHORT).show();return;}super.onBackPressed();}
}
