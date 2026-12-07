package com.nexdrum.musicalworld;

import android.content.Context;
import android.net.Uri;
import android.media.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Incremental MediaExtractor/MediaCodec decode. No playback sink or song analysis cache. */
final class SongDecoder implements AutoCloseable {
    private final MediaExtractor extractor=new MediaExtractor();
    private MediaCodec codec;
    private boolean inputEnded, outputEnded, lastBuffer, initialized, haveNext;
    private int outputIndex=-1, rate, channels, encoding=AudioFormat.ENCODING_PCM_16BIT;
    private ByteBuffer pcm;
    private final MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
    private double phase;
    private float l,r,aL,aR,bL,bR;
    private final int outputRate;
    private long durationMs=-1;
    long durationMs(){return durationMs;}

    SongDecoder(Context context,Uri uri,int outputRate) throws IOException {
        this.outputRate=outputRate;
        try {
            extractor.setDataSource(context,uri,null);
            MediaFormat format=null;
            for(int i=0;i<extractor.getTrackCount();i++){
                MediaFormat f=extractor.getTrackFormat(i);
                String mime=f.getString(MediaFormat.KEY_MIME);
                if(mime!=null&&mime.startsWith("audio/")){
                    extractor.selectTrack(i);format=f;break;
                }
            }
            if(format==null)throw new IOException("No audio track found");
            if(format.containsKey(MediaFormat.KEY_DURATION))durationMs=format.getLong(MediaFormat.KEY_DURATION)/1000;
            rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            codec=MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            codec.configure(format,null,null,0);
            codec.start();
        } catch(IOException|RuntimeException e){close();throw e;}
    }
    private void releaseBuffer(){
        if(outputIndex>=0){
            codec.releaseOutputBuffer(outputIndex,false);
            outputIndex=-1;pcm=null;
            if(lastBuffer)outputEnded=true;
        }
    }
    private boolean refill() throws IOException {
        releaseBuffer();
        long deadline=System.nanoTime()+2_000_000_000L;
        while(!outputEnded){
            if(Thread.currentThread().isInterrupted())throw new IOException("Playback stopped");
            if(System.nanoTime()>deadline)throw new IOException("Audio decoder stalled");
            if(!inputEnded){
                int idx=codec.dequeueInputBuffer(0);
                if(idx>=0){
                    ByteBuffer buffer=codec.getInputBuffer(idx);
                    if(buffer==null)throw new IOException("Decoder input unavailable");
                    buffer.clear();
                    int len=extractor.readSampleData(buffer,0);
                    if(len<0){codec.queueInputBuffer(idx,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnded=true;}
                    else {codec.queueInputBuffer(idx,0,len,extractor.getSampleTime(),0);extractor.advance();}
                }
            }
            int idx=codec.dequeueOutputBuffer(info,5000);
            if(idx==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                MediaFormat f=codec.getOutputFormat();
                rate=f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                channels=f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                encoding=f.containsKey(MediaFormat.KEY_PCM_ENCODING)?f.getInteger(MediaFormat.KEY_PCM_ENCODING):AudioFormat.ENCODING_PCM_16BIT;
                if(channels<1||channels>2)throw new IOException("Choose a mono or stereo audio file");
                if(encoding!=AudioFormat.ENCODING_PCM_16BIT&&encoding!=AudioFormat.ENCODING_PCM_FLOAT)
                    throw new IOException("Unsupported decoded PCM format");
            }else if(idx>=0){
                outputIndex=idx;
                lastBuffer=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                    ByteBuffer b=codec.getOutputBuffer(idx);
                    if(b==null)throw new IOException("Decoder output unavailable");
                    b.position(info.offset);b.limit(info.offset+info.size);
                    pcm=b.slice().order(ByteOrder.LITTLE_ENDIAN);
                    return true;
                }
                releaseBuffer();
            }
        }
        return false;
    }
    private float sample(){
        return encoding==AudioFormat.ENCODING_PCM_FLOAT?pcm.getFloat():pcm.getShort()/32768f;
    }
    private boolean next() throws IOException {
        int bytes=encoding==AudioFormat.ENCODING_PCM_FLOAT?4:2;
        while(pcm==null||pcm.remaining()<channels*bytes){
            if(!refill())return false;
            bytes=encoding==AudioFormat.ENCODING_PCM_FLOAT?4:2;
        }
        l=sample();r=channels==2?sample():l;
        return true;
    }
    /** Linear sample-rate conversion, maintaining continuity across decoder buffers.
     * Returns number of song frames; zero pads at EOF. */
    int fill(float[] left,float[] right) throws IOException {
        if(!initialized){
            initialized=true;
            if(next()){aL=l;aR=r;haveNext=true;}
            else {java.util.Arrays.fill(left,0);java.util.Arrays.fill(right,0);return 0;}
            if(next()){bL=l;bR=r;}else{bL=0;bR=0;}
        }
        int i=0;
        for(;i<left.length&&haveNext;i++){
            left[i]=(float)(aL+(bL-aL)*phase);
            right[i]=(float)(aR+(bR-aR)*phase);
            phase+=(double)rate/outputRate;
            while(phase>=1&&haveNext){
                phase-=1;aL=bL;aR=bR;
                if(next()){bL=l;bR=r;}
                else if(outputEnded){haveNext=false;}
            }
        }
        java.util.Arrays.fill(left,i,left.length,0);
        java.util.Arrays.fill(right,i,right.length,0);
        return i;
    }
    @Override public void close(){
        if(codec!=null){
            try{releaseBuffer();}catch(Exception ignored){}
            try{codec.stop();}catch(Exception ignored){}
            try{codec.release();}catch(Exception ignored){}
            codec=null;
        }
        try{extractor.release();}catch(Exception ignored){}
    }
}
