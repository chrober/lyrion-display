package com.chrober.lmsmaterial.nowplaying;

import android.graphics.Typeface;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;

/** One static Latin TTF for native list previews; never an installed display font. */
final class FontPreviewCache {
    static final long MAX_BYTES = 8L * 1024 * 1024;
    static final int MAX_FILES = 48;
    static final int MAX_PREVIEW_BYTES = 512 * 1024;
    private final File root;
    FontPreviewCache(File cacheDir) { root=new File(cacheDir,"font-previews"); }

    synchronized Typeface get(DownloadedFontStore.Plan plan, FontsourceClient.Transport transport)
            throws Exception {
        DownloadedFontStore.Face face=plan.preview();
        if(face==null||face.ttf.isEmpty())throw new IOException("No Latin preview available");
        if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Cannot create preview cache");
        File file=new File(root,plan.id+"-"+plan.version+"-"+face.weight+".ttf");
        if(file.isFile()) {
            try {
                Typeface cached=Typeface.createFromFile(file);
                file.setLastModified(System.currentTimeMillis());
                prune(file);
                return cached;
            }catch(RuntimeException invalid){file.delete();}
        }
        byte[] bytes=transport.get(face.ttf,null,MAX_PREVIEW_BYTES).body;
        if(bytes.length<12||bytes.length>MAX_PREVIEW_BYTES
                ||!((bytes[0]==0&&bytes[1]==1&&bytes[2]==0&&bytes[3]==0)
                ||(bytes[0]=='O'&&bytes[1]=='T'&&bytes[2]=='T'&&bytes[3]=='O')))
            throw new IOException("Invalid preview font");
        File temporary=File.createTempFile(".preview-", ".tmp",root);
        try {
            try(FileOutputStream output=new FileOutputStream(temporary)){output.write(bytes);}
            Typeface.createFromFile(temporary);
            if(!temporary.renameTo(file))throw new IOException("Cannot save preview");
            Typeface result=Typeface.createFromFile(file);
            file.setLastModified(System.currentTimeMillis());
            prune(file);
            return result;
        }finally{if(temporary.exists())temporary.delete();}
    }

    private void prune(File keep) {
        File[] files=root.listFiles();
        if(files==null)return;
        Arrays.sort(files,Comparator.comparingLong(File::lastModified));
        long bytes=0;int count=0;
        for(File f:files)if(f.isFile()){bytes+=f.length();count++;}
        for(File f:files){
            if(count<=MAX_FILES&&bytes<=MAX_BYTES)break;
            if(f.equals(keep)||!f.isFile())continue;
            long length=f.length();if(f.delete()){count--;bytes-=length;}
        }
    }
}
