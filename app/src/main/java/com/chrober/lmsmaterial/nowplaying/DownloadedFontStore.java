package com.chrober.lmsmaterial.nowplaying;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Iterator;
import org.json.JSONArray;
import org.json.JSONObject;

/** Downloaded static webfonts, installed as one validated app-private directory. */
final class DownloadedFontStore {
    static final String KEY_PREFIX = "online:";
    static final String URL_PREFIX = DisplayFonts.REQUEST_PREFIX + "online/";
    static final int MAX_FAMILY_BYTES = 48 * 1024 * 1024;
    private final File root;
    DownloadedFontStore(File files) { root = new File(files, "downloaded-fonts"); }

    static final class Font {
        final String id, family, version;
        final JSONArray faces;
        Font(String id, String family, String version, JSONArray faces) {
            this.id=id; this.family=family; this.version=version; this.faces=faces;
        }
        String key() { return KEY_PREFIX + id; }
    }

    private static boolean rangeValid(String range) {
        return range != null && range.length() <= 20000 && range.matches(
                "(?i)U[+][0-9a-f?]{1,6}(?:-[0-9a-f]{1,6})?(?:\\s*,\\s*U[+][0-9a-f?]{1,6}(?:-[0-9a-f]{1,6})?)*");
    }
    private static boolean versionValid(String value) {
        return value != null && value.matches("5\\.[0-9]+\\.[0-9]+");
    }
    private static boolean fileValid(String value) {
        return value != null && value.matches("[0-9]{1,4}\\.woff2?");
    }

    private Font load(String id) {
        if (!FontsourceClient.safeId(id)) return null;
        File dir = new File(root, id);
        try (InputStream input = new FileInputStream(new File(dir, "font.json"))) {
            JSONObject data = new JSONObject(new String(FontsourceClient.read(input,
                    FontsourceClient.MAX_JSON), StandardCharsets.UTF_8));
            String family = data.getString("family"), version = data.getString("version");
            JSONArray faces = data.getJSONArray("faces");
            if (!id.equals(data.getString("id")) || family.trim().isEmpty() || family.length()>200
                    || !versionValid(version) || faces.length()==0 || faces.length()>1000
                    || !new File(dir, "LICENSE").isFile()) return null;
            for (int i=0;i<faces.length();i++) {
                JSONObject face=faces.getJSONObject(i);
                int weight=face.getInt("weight");
                if (weight<100||weight>900||weight%100!=0
                        || !rangeValid(face.getString("range"))) return null;
                for (String kind : new String[]{"woff", "woff2"}) {
                    String name=face.getString(kind);
                    if (!fileValid(name)||!name.endsWith("."+kind)
                            ||!new File(dir,name).isFile()) return null;
                }
            }
            return new Font(id,family,version,faces);
        } catch(Exception invalid) { return null; }
    }

    synchronized List<Font> installed() {
        List<Font> fonts = new ArrayList<>();
        File[] dirs = root.listFiles();
        if (dirs != null) for (File dir : dirs) {
            Font f=load(dir.getName());
            if(f!=null) fonts.add(f);
        }
        return fonts;
    }

    synchronized Font selected(String key) {
        return key != null && key.startsWith(KEY_PREFIX) ? load(key.substring(KEY_PREFIX.length())) : null;
    }

    synchronized String css(String key) {
        Font f=selected(key);
        if(f==null) return "";
        String name="LyrionOnline-"+f.id;
        StringBuilder css=new StringBuilder();
        try {
            for(int i=0;i<f.faces.length();i++){
                JSONObject face=f.faces.getJSONObject(i);
                css.append("@font-face{font-family:").append(name)
                   .append(";font-style:normal;font-weight:").append(face.getInt("weight"))
                   .append(";src:url(").append(URL_PREFIX).append(f.id).append("/").append(face.getString("woff2"))
                   .append(") format(\"woff2\"),url(").append(URL_PREFIX).append(f.id).append("/")
                   .append(face.getString("woff")).append(") format(\"woff\");unicode-range:")
                   .append(face.getString("range").replaceAll("\\s+", " ")).append(";font-display:swap;}");
            }
            css.append("#np-track-info{font-family:").append(name).append(",Roboto,sans-serif;}");
            return css.toString();
        } catch(Exception invalid) { return ""; }
    }

    synchronized InputStream open(String path) throws IOException {
        if(path==null||!path.startsWith(URL_PREFIX)) return null;
        String[] parts=path.substring(URL_PREFIX.length()).split("/",-1);
        if(parts.length!=2||!FontsourceClient.safeId(parts[0])||!fileValid(parts[1])) return null;
        Font f=load(parts[0]);
        if(f==null) return null;
        for(int i=0;i<f.faces.length();i++){
            JSONObject face=f.faces.optJSONObject(i);
            if(face!=null&&(parts[1].equals(face.optString("woff"))||parts[1].equals(face.optString("woff2"))))
                return new FileInputStream(new File(new File(root,f.id),parts[1]));
        }
        return null;
    }

    synchronized boolean remove(String id) {
        if(!FontsourceClient.safeId(id)) return false;
        File dir=new File(root,id);
        return !dir.exists()||delete(dir);
    }

    private static boolean delete(File file) {
        File[] children=file.listFiles();
        if(children!=null) for(File child:children) if(!delete(child)) return false;
        return file.delete();
    }
    private static void write(File file, byte[] bytes) throws IOException {
        try(FileOutputStream output=new FileOutputStream(file)){
            output.write(bytes);
            output.getFD().sync();
        }
    }

    // Static v5 detail response contains real files by weight/style/subset.
    // The pinned package version is extracted from the returned exact URLs.
    static String exactVersion(String url, String id, String subset, int weight, String extension)
            throws IOException {
        String prefix="https://cdn.jsdelivr.net/fontsource/fonts/"+id+"@";
        String suffix="/"+subset+"-"+weight+"-normal."+extension;
        if(!url.startsWith(prefix)||!url.endsWith(suffix)||url.length()<prefix.length()+suffix.length())
            throw new IOException("Unexpected static font URL");
        String v=url.substring(prefix.length(),url.length()-suffix.length());
        if(!versionValid(v)) throw new IOException("Unsupported font package version");
        return v;
    }

    static void validateFont(byte[] bytes, String kind) throws IOException {
        if(bytes.length<44||bytes[0]!='w'||bytes[1]!='O'||bytes[2]!='F'
                ||bytes[3]!=("woff2".equals(kind)?'2':'F'))
            throw new IOException("Invalid "+kind+" font");
        long length=((bytes[8]&255L)<<24)|((bytes[9]&255L)<<16)|((bytes[10]&255L)<<8)|(bytes[11]&255L);
        if(length!=bytes.length) throw new IOException("Truncated font");
    }

    synchronized Font install(String id, FontsourceClient.Transport transport) throws Exception {
        if(!FontsourceClient.safeId(id)) throw new IOException("Invalid font ID");
        Font existing=load(id);
        if(existing!=null) return existing;
        if(DisplayFonts.index(id)!=0) throw new IOException("Font already built in");
        JSONObject detail=new JSONObject(transport.get("https://api.fontsource.org/v1/fonts/"+id,
                null,FontsourceClient.MAX_JSON).text());
        String family=detail.getString("family");
        if(!id.equals(detail.getString("id"))||!"google".equals(detail.getString("type"))
                ||family.trim().isEmpty()||family.length()>200) throw new IOException("Invalid font details");
        JSONObject variants=detail.getJSONObject("variants"), ranges=detail.getJSONObject("unicodeRange");
        List<Integer> available=new ArrayList<>();
        Iterator<String> keys=variants.keys();
        while(keys.hasNext()){
            String k=keys.next();
            if(!k.matches("[1-9]00")) continue;
            JSONObject v=variants.optJSONObject(k);
            if(v!=null&&v.optJSONObject("normal")!=null&&v.getJSONObject("normal").length()>0)
                available.add(Integer.parseInt(k));
        }
        if(available.isEmpty()) throw new IOException("No compatible static font package is available");
        int regular=nearest(available,400), medium=nearest(available,500);
        List<Integer> weights=new ArrayList<>();
        weights.add(regular); if(medium!=regular) weights.add(medium);
        if(!root.isDirectory()&&!root.mkdirs()) throw new IOException("Cannot create font storage");
        File staging=File.createTempFile(".install-", "",root);
        if(!staging.delete()||!staging.mkdir()) throw new IOException("Cannot prepare font download");
        try {
            JSONArray faces=new JSONArray(); String version=null; long bytes=0;
            for(int weight:weights){
                JSONObject normal=variants.getJSONObject(String.valueOf(weight)).getJSONObject("normal");
                Iterator<String> subsets=normal.keys();
                while(subsets.hasNext()){
                    String subset=subsets.next();
                    if(!FontsourceClient.safeId(subset)) throw new IOException("Invalid font subset");
                    String range=ranges.optString(subset,"");
                    if(!rangeValid(range)) throw new IOException("Missing or invalid Unicode range");
                    JSONObject urls=normal.getJSONObject(subset).getJSONObject("url");
                    JSONObject face=new JSONObject();
                    face.put("weight",weight); face.put("range",range);
                    for(String kind:new String[]{"woff2","woff"}){
                        String url=urls.getString(kind);
                        String v=exactVersion(url,id,subset,weight,kind);
                        if(version==null) version=v;
                        if(!version.equals(v)) throw new IOException("Mixed font package versions");
                        byte[] content=transport.get(url,null,FontsourceClient.MAX_FONT).body;
                        validateFont(content,kind);
                        bytes+=content.length;
                        if(bytes>MAX_FAMILY_BYTES||faces.length()>=1000)
                            throw new IOException("Font exceeds local download limit");
                        String name=faces.length()+"."+kind;
                        write(new File(staging,name),content);
                        face.put(kind,name);
                    }
                    faces.put(face);
                }
            }
            if(version==null||faces.length()==0) throw new IOException("No font files available");
            byte[] license=transport.get("https://cdn.jsdelivr.net/npm/@fontsource/"+id+"@"+version+"/LICENSE",
                    null,256*1024).body;
            if(license.length<100) throw new IOException("Missing font license");
            write(new File(staging,"LICENSE"),license);
            JSONObject metadata=new JSONObject();
            metadata.put("id",id);metadata.put("family",family);metadata.put("version",version);metadata.put("faces",faces);
            write(new File(staging,"font.json"),metadata.toString().getBytes(StandardCharsets.UTF_8));
            File dest=new File(root,id);
            if(dest.exists()&&!delete(dest)) throw new IOException("Cannot replace incomplete font");
            if(!staging.renameTo(dest)) throw new IOException("Cannot finalize font installation");
            Font installed=load(id);
            if(installed==null) {delete(dest);throw new IOException("Invalid installed font");}
            return installed;
        } finally {if(staging.exists()) delete(staging);}
    }
    private static int nearest(List<Integer> weights,int wanted){
        int best=weights.get(0);
        for(int n:weights) if(Math.abs(n-wanted)<Math.abs(best-wanted)
                || (Math.abs(n-wanted)==Math.abs(best-wanted)&&n<best)) best=n;
        return best;
    }
}
