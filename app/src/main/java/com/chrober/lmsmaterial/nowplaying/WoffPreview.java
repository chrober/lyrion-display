package com.chrober.lmsmaterial.nowplaying;

import android.graphics.Typeface;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** Converts a bounded local WOFF 1 font to SFNT for Android's native Typeface. */
final class WoffPreview {
    private static final int LIMIT=16*1024*1024;
    static Typeface load(byte[] woff,File cache) throws IOException {
        byte[] sfnt=decode(woff);
        File file=File.createTempFile("font-preview-", ".ttf",cache);
        try {
            try(FileOutputStream out=new FileOutputStream(file)){out.write(sfnt);}
            try{return Typeface.createFromFile(file);}
            catch(RuntimeException invalid){throw new IOException("Invalid local font",invalid);}
        }finally{file.delete();}
    }
    static byte[] decode(byte[] input) throws IOException {
        if(input.length<44||input.length>FontsourceClient.MAX_FONT)throw new IOException("Invalid WOFF size");
        ByteBuffer in=ByteBuffer.wrap(input).order(ByteOrder.BIG_ENDIAN);
        if(in.getInt(0)!=0x774f4646||in.getInt(8)!=input.length)throw new IOException("Invalid WOFF header");
        int tables=in.getShort(12)&0xffff, declared=in.getInt(16);
        if(tables<1||tables>256||44+20*tables>input.length||declared<12+16*tables||declared>LIMIT)
            throw new IOException("Invalid WOFF table directory");
        byte[] result=new byte[declared];ByteBuffer out=ByteBuffer.wrap(result).order(ByteOrder.BIG_ENDIAN);
        out.putInt(in.getInt(4));out.putShort((short)tables);
        int power=Integer.highestOneBit(tables),selector=Integer.numberOfTrailingZeros(power);
        out.putShort((short)(power*16));out.putShort((short)selector);out.putShort((short)(tables*16-power*16));
        int dst=12+16*tables;
        for(int i=0;i<tables;i++){
            int entry=44+20*i,tag=in.getInt(entry),offset=in.getInt(entry+4),compressed=in.getInt(entry+8),size=in.getInt(entry+12);
            int padded=(size+3)&~3;
            if(offset<0||compressed<0||size<0||compressed>size||padded<size||offset>input.length-compressed||dst>declared-padded)
                throw new IOException("Invalid WOFF table");
            int directory=12+16*i;
            out.putInt(directory,tag);out.putInt(directory+4,in.getInt(entry+16));
            out.putInt(directory+8,dst);out.putInt(directory+12,size);
            if(compressed==size)System.arraycopy(input,offset,result,dst,size);
            else {
                Inflater inflater=new Inflater();
                try {
                    inflater.setInput(input,offset,compressed);
                    int count=0;
                    while(count<size&&!inflater.finished()){
                        int n=inflater.inflate(result,dst+count,size-count);
                        if(n==0)break;
                        count+=n;
                    }
                    if(count!=size||!inflater.finished())throw new IOException("Incomplete WOFF table");
                }catch(DataFormatException invalid){throw new IOException("Invalid compressed WOFF table",invalid);}
                finally{inflater.end();}
            }
            dst+=padded;
        }
        if(dst!=declared)throw new IOException("Invalid SFNT size");
        return result;
    }
}
