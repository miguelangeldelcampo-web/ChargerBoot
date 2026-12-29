package ar.migue.chargerboot;
import org.json.JSONObject;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class CatalogTest {
    private static int count=0;
    private static void check(boolean b,String title){if(!b)throw new AssertionError(title);count++;System.out.println("PASS "+title);}
    private static boolean rejects(byte[] b){try{CatalogData.parse(b);return false;}catch(Exception e){return true;}}
    public static void main(String[] args) throws Exception{
        byte[] bytes=Files.readAllBytes(Paths.get(args[0]));
        CatalogData data=CatalogData.parse(bytes);
        check(data.entries.size()==5425,"Exact verified snapshot size");
        check(data.entries.values().stream().filter(CatalogData.Entry::recommended).count()==3016,"3016 recommended records");
        check(!data.entries.get("android.ext.shared").recommended(),"Unsafe system library is not recommended");
        check(CatalogData.validPackage("com.sec.android.app.example")&&!CatalogData.validPackage("com.bad;reboot")&&!CatalogData.validPackage("com.x\n"),"Shell-safe package validation");
        check(rejects("{}".getBytes(StandardCharsets.UTF_8)),"Reject truncated catalog");
        check(rejects(Arrays.copyOf(bytes,10000)),"Reject incomplete JSON");
        check(rejects(new byte[CatalogData.MAX_BYTES+1]),"Reject oversized payload");
        JSONObject src=new JSONObject(new String(bytes,StandardCharsets.UTF_8));
        JSONObject badRoot=new JSONObject(src.toString());
        badRoot.put("com.bad;reboot",new JSONObject(src.getJSONObject("org.lineageos.jelly").toString()));
        check(rejects(badRoot.toString().getBytes(StandardCharsets.UTF_8)),"Reject injection in catalog keys");
        JSONObject badItem=new JSONObject(src.toString());badItem.getJSONObject("org.lineageos.jelly").remove("description");
        check(rejects(badItem.toString().getBytes(StandardCharsets.UTF_8)),"Reject incomplete record");
        JSONObject changed=new JSONObject(src.toString());changed.getJSONObject("org.lineageos.jelly").put("removal","UnknownFutureRisk");
        check(!CatalogData.parse(changed.toString().getBytes(StandardCharsets.UTF_8)).entries.get("org.lineageos.jelly").recommended(),"New risk categories are read-only");
        Map<String,CatalogData.Entry> m=new HashMap<>();
        m.put("com.example.target",new CatalogData.Entry("com.example.target","Oem","Recommended","",Collections.emptyList(),Arrays.asList("com.example.need"),Collections.emptyList()));
        m.put("com.example.dep",new CatalogData.Entry("com.example.dep","Oem","Recommended","",Arrays.asList("com.example.target"),Collections.emptyList(),Collections.emptyList()));
        CatalogData sample=new CatalogData(m);
        Set<String> active=new HashSet<>(Arrays.asList("com.example.target","com.example.need","com.example.dep"));
        check(sample.activeDependents("com.example.target",active).size()==2,"Forward and reverse active dependent protection");
        check(sample.activeDependents("com.example.target",Collections.singleton("com.example.target")).isEmpty(),"Inactive dependents do not block");
        System.out.println("Passed "+count+" catalog tests");
    }
}
