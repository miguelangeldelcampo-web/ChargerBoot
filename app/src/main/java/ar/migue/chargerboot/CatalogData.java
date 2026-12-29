package ar.migue.chargerboot;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class CatalogData {
    static final int MAX_BYTES=8*1024*1024;
    static final String UPSTREAM="https://raw.githubusercontent.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/main/resources/assets/uad_lists.json";
    static final String INITIAL_BLOB="8a0924f6a69abcdac710e8c0264e158746799a83";
    static final Set<String> KNOWN_RISKS=new HashSet<>(Arrays.asList("Recommended","Advanced","Expert","Unsafe"));
    static final class Entry {
        final String pkg,group,risk,description;
        final List<String> dependencies,neededBy,labels;
        Entry(String p,String g,String r,String d,List<String> dep,List<String> need,List<String> lab){
            pkg=p;group=g;risk=r;description=d;dependencies=dep;neededBy=need;labels=lab;
        }
        boolean recommended(){return "Recommended".equals(risk);}
    }
    static boolean validPackage(String p){return p!=null&&p.length()<=255&&p.matches("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*");}
    final Map<String,Entry> entries;
    CatalogData(Map<String,Entry> values){entries=Collections.unmodifiableMap(values);}
    private static List<String> list(JSONObject obj,String k,boolean packages) throws Exception{
        JSONArray arr=obj.getJSONArray(k); List<String> result=new ArrayList<>();
        if(arr.length()>1024)throw new IllegalArgumentException("Lista excesiva: "+k);
        for(int i=0;i<arr.length();i++){
            Object v=arr.get(i);if(!(v instanceof String)|| (packages&&!validPackage((String)v)))throw new IllegalArgumentException("Valor inválido: "+k);
            result.add((String)v);
        }
        return Collections.unmodifiableList(result);
    }
    static CatalogData parse(byte[] data) throws Exception{
        if(data.length==0||data.length>MAX_BYTES)throw new IllegalArgumentException("Tamaño de catálogo inválido");
        JSONTokener tok=new JSONTokener(new String(data,StandardCharsets.UTF_8));
        Object value=tok.nextValue();
        if(!(value instanceof JSONObject)||tok.nextClean()!=0)throw new IllegalArgumentException("JSON inesperado");
        JSONObject root=(JSONObject)value;
        if(root.length()<1000||root.length()>30000)throw new IllegalArgumentException("Cantidad de paquetes no plausible");
        Map<String,Entry> map=new TreeMap<>();Set<String> risks=new HashSet<>();
        Iterator<String> keys=root.keys();
        while(keys.hasNext()){
            String p=keys.next();if(!validPackage(p))throw new IllegalArgumentException("Identificador de paquete inválido");
            JSONObject item=root.getJSONObject(p);
            Object risk=item.get("removal"),group=item.get("list"),description=item.get("description");
            if(!(risk instanceof String)||!(group instanceof String)||!(description instanceof String))throw new IllegalArgumentException("Campos no válidos: "+p);
            String r=(String)risk,g=(String)group,d=(String)description;
            if(r.length()>80||g.length()>80||d.length()>100000)throw new IllegalArgumentException("Campos demasiado largos");
            risks.add(r);
            map.put(p,new Entry(p,g,r,d,list(item,"dependencies",true),list(item,"neededBy",true),list(item,"labels",false)));
        }
        if(!risks.containsAll(KNOWN_RISKS))throw new IllegalArgumentException("Faltan categorías UAD esperadas");
        return new CatalogData(map);
    }
    // Guard reported dependents in both directions; unknown dependencies are not assumed safe.
    Set<String> activeDependents(String pkg,Set<String> enabled){
        Set<String> blocked=new TreeSet<>();Entry item=entries.get(pkg);
        if(item!=null)for(String dep:item.neededBy)if(!dep.equals(pkg)&&enabled.contains(dep))blocked.add(dep);
        for(String p:enabled){Entry e=entries.get(p);if(e!=null&&!p.equals(pkg)&&e.dependencies.contains(pkg))blocked.add(p);}
        return blocked;
    }
}
