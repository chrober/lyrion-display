package com.chrober.lmsmaterial.nowplaying;

import android.graphics.Typeface;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;

/** One static Latin TTF for native list previews; never an installed display font. */
final class FontPreviewCache {
    static final long MAX_BYTES = 16L * 1024 * 1024;
    static final int MAX_FILES = 128;
    static final long FRESH_MS = 24L * 60 * 60 * 1000;
    static final int MAX_PREVIEW_BYTES = 512 * 1024;
    private final File root;
    FontPreviewCache(File cacheDir) { root=new File(cacheDir,"font-previews"); }

    // A cached preview is an optional approximation; installing a font still
    // performs a fresh package preflight. Bound staleness even for frequent use.
    synchronized Typeface getFresh(String id, long now) {
        return getCached(id, now, true);
    }

    synchronized Typeface getCached(String id, long now, boolean requireFresh) {
        if(!FontsourceClient.safeId(id))return null;
        File[] files=root.listFiles();
        if(files==null)return null;
        File newest=null;
        for(File file:files) {
            long age=now-file.lastModified();
            if(file.isFile() && file.getName().startsWith(id.length()+"-"+id+"--") &&
                    file.getName().endsWith(".ttf") && age>=0 && (!requireFresh || age<FRESH_MS) &&
                    (newest==null || file.lastModified()>newest.lastModified()))newest=file;
        }
        if(newest==null)return null;
        try{return Typeface.createFromFile(newest);}
        catch(RuntimeException invalid){newest.delete();return null;}
    }

    Typeface get(DownloadedFontStore.Plan plan, FontsourceClient.Transport transport)
            throws Exception {
        DownloadedFontStore.Face face=plan.preview();
        if(face==null||face.ttf.isEmpty())throw new IOException("No Latin preview available");
        if(!root.isDirectory()&&!root.mkdirs()&&!root.isDirectory())throw new IOException("Cannot create preview cache");
        File file=new File(root,plan.id.length()+"-"+plan.id+"--"+plan.version+"-"+face.weight+".ttf");
        synchronized(this){
            if(file.isFile()) {
                try {
                    Typeface cached=Typeface.createFromFile(file);
                    // The online preflight confirmed that this version remains current.
                    file.setLastModified(System.currentTimeMillis());
                    prune(file);
                    return cached;
                }catch(RuntimeException invalid){file.delete();}
            }
        }
        // Do not hold the cache lock while waiting for the network: a slow
        // font must not block other already-cached or visible previews.
        byte[] bytes=transport.get(face.ttf,null,MAX_PREVIEW_BYTES).body;
        if(bytes.length<12||bytes.length>MAX_PREVIEW_BYTES
                ||!((bytes[0]==0&&bytes[1]==1&&bytes[2]==0&&bytes[3]==0)
                ||(bytes[0]=='O'&&bytes[1]=='T'&&bytes[2]=='T'&&bytes[3]=='O')))
            throw new IOException("Invalid preview font");
        File temporary=File.createTempFile(".preview-", ".tmp",root);
        try {
            try(FileOutputStream output=new FileOutputStream(temporary)){output.write(bytes);}
            Typeface.createFromFile(temporary);
            synchronized(this){
                if(!temporary.renameTo(file))throw new IOException("Cannot save preview");
                Typeface result=Typeface.createFromFile(file);
                file.setLastModified(System.currentTimeMillis());
                prune(file);
                return result;
            }
        }finally{if(temporary.exists())temporary.delete();}
    }

    private void prune(File keep) {
        File[] files=root.listFiles();
        if(files==null)return;
        Arrays.sort(files,(a,b)->Long.compare(a.lastModified(),b.lastModified()));
        long bytes=0;int count=0;
        for(File f:files)if(f.isFile()&&f.getName().endsWith(".ttf")){bytes+=f.length();count++;}
        for(File f:files){
            if(count<=MAX_FILES&&bytes<=MAX_BYTES)break;
            if(f.equals(keep)||!f.isFile()||!f.getName().endsWith(".ttf"))continue;
            long length=f.length();if(f.delete()){count--;bytes-=length;}
        }
    }
}
