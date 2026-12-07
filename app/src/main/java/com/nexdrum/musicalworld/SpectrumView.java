package com.nexdrum.musicalworld;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Read-only view of live analysis magnitudes; no DSP work on the UI thread. */
final class SpectrumView extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private SpectralGate.SpectrumFrame frame;
    private final float density;
    private static final int BG=0xff16151e,GRID=0xff353342,MUTED=0xffb1aabc;
    SpectrumView(Context context){super(context);density=getResources().getDisplayMetrics().density;
        setContentDescription("Live spectrum: MP3 ceiling, microphone and gated output");
    }
    void setSpectrum(SpectralGate.SpectrumFrame next){if(frame!=next){frame=next;invalidate();}}
    private float dp(float v){return v*density;}
    private float x(double hz,float left,float right){return left+(right-left)*(float)(Math.log(hz/30)/Math.log(24000.0/30));}
    private float y(double db,float top,float bottom){return bottom-(bottom-top)*(float)Math.max(0,Math.min(1,(db+72)/72));}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        float w=getWidth(),h=getHeight(),left=dp(34),right=w-dp(9),top=dp(10),bottom=h-dp(23);
        if(right<=left||bottom<=top)return;
        paint.setStyle(Paint.Style.FILL);paint.setColor(BG);c.drawRoundRect(0,0,w,h,dp(10),dp(10),paint);
        paint.setTextSize(dp(10));paint.setStrokeWidth(dp(1));
        for(int db=0;db>=-72;db-=18){
            float yy=y(db,top,bottom);paint.setColor(GRID);c.drawLine(left,yy,right,yy,paint);
            paint.setColor(MUTED);paint.setTextAlign(Paint.Align.RIGHT);c.drawText(""+db,left-dp(4),yy+dp(3),paint);
        }
        int[] hz={50,100,500,1000,5000,10000};
        paint.setTextAlign(Paint.Align.CENTER);
        for(int f:hz){
            float xx=x(f,left,right);paint.setColor(GRID);c.drawLine(xx,top,xx,bottom,paint);
            paint.setColor(MUTED);c.drawText(f>=1000?(f/1000)+"k":""+f,xx,h-dp(6),paint);
        }
        if(frame==null){
            paint.setColor(MUTED);paint.setTextSize(dp(12));c.drawText("Start a song to see its spectrum",(left+right)/2,(top+bottom)/2,paint);return;
        }
        drawTrace(c,frame.environment,0xff67d6be,left,right,top,bottom,1.2f);
        drawTrace(c,frame.gated,0xffb6a4ff,left,right,top,bottom,2f);
        drawTrace(c,frame.song,0xfff276bb,left,right,top,bottom,1.5f);
    }
    private void drawTrace(Canvas c,float[] values,int color,float left,float right,float top,float bottom,float stroke){
        path.reset();
        for(int i=0;i<values.length;i++){
            float xx=left+(right-left)*(i+.5f)/values.length;
            float yy=y(20*Math.log10(Math.max(1e-9,values[i])),top,bottom);
            if(i==0)path.moveTo(xx,yy);else path.lineTo(xx,yy);
        }
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(stroke));paint.setColor(color);c.drawPath(path,paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
