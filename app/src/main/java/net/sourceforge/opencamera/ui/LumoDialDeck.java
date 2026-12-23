package net.sourceforge.opencamera.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;
import java.util.Locale;

import net.sourceforge.opencamera.MainActivity;
import net.sourceforge.opencamera.MyApplicationInterface;
import net.sourceforge.opencamera.R;
import net.sourceforge.opencamera.cameracontroller.CameraController;
import net.sourceforge.opencamera.preview.Preview;

/** LUMO's persistent, capability-aware manual control deck.
 * Uses the existing camera engine and preference setters, rather than a second camera session.
 */
public class LumoDialDeck extends View {
    private static final String[] LABEL = {"ISO", "TIME", "f/", "EV", "FOCUS", "WB"};
    private static final int AMBER = Color.rgb(255,176,75);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final MainActivity activity;
    private final String[] values = new String[6];
    private final String[] modes = new String[6];
    private final boolean[] adjustable = new boolean[6];
    private final float[] dialPosition = new float[6];
    private int selected = -1;
    private float downX, downY, lastX, lastY, travel;
    private boolean dragged;
    private long lastHaptic;

    public LumoDialDeck(Context context, AttributeSet attrs) {
        super(context, attrs);
        activity = (MainActivity) context;
        density = getResources().getDisplayMetrics().density;
        setContentDescription("LUMO: ISO, shutter speed, aperture, exposure compensation, focus, white balance. Tap for auto or manual, drag to adjust.");
        setFocusable(true);
    }

    private float dp(float v) { return v * density; }
    private int columns() { return getWidth() > dp(390) ? 6 : 3; }
    private boolean active() {
        Preview p = activity.getPreview();
        MainUI ui = activity.getMainUI();
        return p != null && ui != null && p.getCameraController() != null
                && !p.isPreviewStarting() && !p.isVideo() && !p.isTakingPhoto()
                && !ui.inImmersiveMode() && !ui.popupIsOpen() && !ui.isExposureUIOpen()
                && activity.findViewById(R.id.exposure).getVisibility() == View.VISIBLE;
    }
    private boolean manualExposure() {
        return !CameraController.ISO_DEFAULT.equals(activity.getApplicationInterface().getISOPref());
    }
    private boolean manualWB() {
        return "manual".equals(activity.getApplicationInterface().getWhiteBalancePref());
    }
    private boolean manualFocus(Preview p) { return "focus_mode_manual2".equals(p.getCurrentFocusValue()); }
    private boolean canFocus(Preview p) {
        List<String> options = p.getSupportedFocusValues();
        return options != null && options.contains("focus_mode_manual2") && p.getMinimumFocusDistance() > 0;
    }
    private int measuredISO(Preview p, CameraController c) {
        int value = manualExposure() ? c.getISO() : c.captureResultHasIso() ? c.captureResultIso() : c.getISO();
        return Math.max(p.getMinimumISO(), Math.min(p.getMaximumISO(), value > 0 ? value : 100));
    }
    private long measuredTime(Preview p, CameraController c) {
        long value = manualExposure() ? c.getExposureTime() : c.captureResultHasExposureTime() ? c.captureResultExposureTime() : c.getExposureTime();
        return Math.max(p.getMinimumExposureTime(), Math.min(p.getMaximumExposureTime(), value > 0 ? value : 16666667L));
    }
    private float currentAperture(CameraController c) {
        float a = activity.getApplicationInterface().getAperturePref();
        return a > 0 ? a : c.captureResultHasAperture() ? c.captureResultAperture() : 0;
    }

    private void readValues() {
        Preview p = activity.getPreview();
        CameraController c = p.getCameraController();
        boolean manual = manualExposure(), wb = manualWB(), mf = manualFocus(p);
        adjustable[0] = p.supportsISORange();
        adjustable[1] = adjustable[0] && p.supportsExposureTime();
        float[] apertures = p.getSupportedApertures();
        adjustable[2] = apertures != null && apertures.length > 1;
        adjustable[3] = p.supportsExposures() && !manual;
        adjustable[4] = canFocus(p);
        adjustable[5] = p.supportsWhiteBalanceTemperature();
        values[0] = adjustable[0] ? Integer.toString(measuredISO(p,c)) : "--";
        values[1] = adjustable[1] ? p.getExposureTimeString(measuredTime(p,c), false) : "--";
        float a = currentAperture(c);
        values[2] = a > 0 ? String.format(Locale.US,"%.1f",a) : "--";
        values[3] = p.supportsExposures() ? p.getExposureCompensationShortString(p.getCurrentExposure()) : "--";
        float f = c.getFocusDistance();
        values[4] = mf ? (f < 0.001f ? "INF" : String.format(Locale.US,"%.2fm",1f/f)) : "AF";
        values[5] = wb ? c.getWhiteBalanceTemperature()+"K" : "AWB";
        modes[0] = adjustable[0] ? (manual ? "M" : "AUTO") : "N/A";
        modes[1] = adjustable[1] ? (manual ? "M" : "AUTO") : "N/A";
        modes[2] = adjustable[2] ? "LENS" : "FIXED";
        modes[3] = adjustable[3] ? "AE" : manual ? "M LOCK" : "N/A";
        modes[4] = adjustable[4] ? (mf ? "M" : "AUTO") : "FIXED";
        modes[5] = adjustable[5] ? (wb ? "M" : "AUTO") : "N/A";
    }

    private void text(Canvas c,String s,float x,float y,float size,int color,boolean bold) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTypeface(Typeface.create("sans-serif-condensed",bold ? Typeface.BOLD : Typeface.NORMAL));
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText(s,x,y,paint);
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (active()) {
            readValues();
            int cols=columns(), rows=6/cols;
            float w=getWidth()/(float)cols, h=getHeight()/(float)rows;
            for(int i=0;i<6;i++) {
                float x=(i%cols)*w, y=(i/cols)*h, cx=x+w/2;
                float r=Math.min(dp(24), Math.min(w*.32f,h*.28f));
                float cy=y+h*.39f;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(selected==i ? 0xf5343029 : 0xe9181d21);
                c.drawRoundRect(x+dp(2),y+dp(2),x+w-dp(2),y+h-dp(2),dp(10),dp(10),paint);
                paint.setColor(0xff30383e);
                c.drawCircle(cx,cy,r,paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1));
                paint.setColor(adjustable[i]?0xff59636a:0xff41494d);
                c.drawCircle(cx,cy,r-dp(1),paint);
                for(int k=0;k<32;k++){
                    double angle=k*Math.PI/16+dialPosition[i];
                    float co=(float)Math.cos(angle),si=(float)Math.sin(angle);
                    paint.setColor(k%4==0?0xffa0a9ad:0xff626c71);
                    c.drawLine(cx+co*(r-dp(5)),cy+si*(r-dp(5)),cx+co*(r-dp(1)),cy+si*(r-dp(1)),paint);
                }
                paint.setStrokeWidth(dp(2));
                paint.setColor(adjustable[i]?AMBER:0xff737b7f);
                c.drawLine(cx,cy-r-dp(2),cx,cy-r+dp(6),paint);
                float unit=Math.min(dp(15), w*.16f);
                text(c,LABEL[i],cx,cy+dp(4),unit,adjustable[i]?Color.WHITE:0xffa0a8aa,true);
                text(c,values[i],cx,y+h*.80f,Math.min(dp(15),w*.15f),adjustable[i]?AMBER:0xffa0a8aa,true);
                text(c,modes[i],cx,y+h*.96f-dp(2),dp(9),0xffb5c0c5,false);
            }
        }
        // Preview capture results change even without touch; no extra camera request is issued.
        if (getWindowVisibility()==VISIBLE && isShown()) postInvalidateDelayed(250);
    }

    private boolean startManualExposure(Preview p,CameraController c,int step,int id) {
        MyApplicationInterface app=activity.getApplicationInterface();
        if (!p.supportsISORange()) return false;
        int iso=measuredISO(p,c);
        long time=measuredTime(p,c);
        if(id==0 && step!=0) iso=nextISO(p,iso,step);
        if(id==1 && step!=0) time=nextTime(p,time,step);
        app.setISOPref(Integer.toString(iso));
        if(p.supportsExposureTime()) app.setExposureTimePref(time);
        activity.updateForSettings(true,"");
        return true;
    }
    private int nextISO(Preview p,int value,int step) {
        long n=Math.round(value*Math.pow(2,step/3.0));
        return (int)Math.max(p.getMinimumISO(),Math.min(p.getMaximumISO(),n));
    }
    private long nextTime(Preview p,long value,int step) {
        long n=Math.round(value*Math.pow(2,step/3.0));
        return Math.max(p.getMinimumExposureTime(),Math.min(p.getMaximumExposureTime(),n));
    }
    private boolean adjust(int id,int step,boolean tap) {
        if(!active()) return false;
        readValues();
        if(!adjustable[id]) return false;
        Preview p=activity.getPreview();
        CameraController c=p.getCameraController();
        MyApplicationInterface app=activity.getApplicationInterface();
        switch(id) {
            case 0:
            case 1:
                if(tap && manualExposure()) {
                    app.setISOPref(CameraController.ISO_DEFAULT);
                    app.setExposureTimePref(CameraController.EXPOSURE_TIME_DEFAULT);
                    activity.updateForSettings(true,"");
                } else if(!manualExposure()) {
                    return startManualExposure(p,c,step,id);
                } else if(id==0) {
                    int old=c.getISO(), next=nextISO(p,old,step);
                    if(next==old)return false;
                    p.setISO(next);
                } else {
                    long old=c.getExposureTime(),next=nextTime(p,old,step);
                    if(next==old)return false;
                    p.setExposureTime(next);
                }
                return true;
            case 2:
                float[] a=p.getSupportedApertures();
                if(a==null || a.length<2)return false;
                int k=0;float current=currentAperture(c);
                for(int j=1;j<a.length;j++)if(Math.abs(a[j]-current)<Math.abs(a[k]-current))k=j;
                int next=tap?(k+1)%a.length:Math.max(0,Math.min(a.length-1,k+step));
                if(next==k)return false;
                c.setAperture(a[next]);app.setAperture(a[next]);return true;
            case 3:
                int ev=p.getCurrentExposure();
                int newEV=tap?0:Math.max(p.getMinimumExposure(),Math.min(p.getMaximumExposure(),ev+step));
                if(newEV==ev)return false;
                p.setExposure(newEV);return true;
            case 4:
                if(tap && manualFocus(p)) {
                    List<String> opts=p.getSupportedFocusValues();
                    String auto=opts.contains("focus_mode_continuous_picture")?"focus_mode_continuous_picture":"focus_mode_auto";
                    if(opts.contains(auto))p.updateFocus(auto,true,true);else return false;
                } else {
                    if(!manualFocus(p))p.updateFocus("focus_mode_manual2",true,false);
                    if(!tap) {
                        float max=p.getMinimumFocusDistance();
                        p.setFocusDistance(Math.max(0,Math.min(max,c.getFocusDistance()+step*max/40f)),false,false);
                    }
                }
                return true;
            case 5:
                if(tap && manualWB()) {
                    app.setWhiteBalancePref("auto");activity.updateForSettings(true,"");
                } else if(!manualWB()) {
                    List<String> opts=p.getSupportedWhiteBalances();
                    if(opts==null || !opts.contains("manual"))return false;
                    app.setWhiteBalancePref("manual");
                    app.setWhiteBalanceTemperaturePref(Math.max(p.getMinimumWhiteBalanceTemperature(),Math.min(p.getMaximumWhiteBalanceTemperature(),5000+step*100)));
                    activity.updateForSettings(true,"");
                } else {
                    int old=c.getWhiteBalanceTemperature(),temp=Math.max(p.getMinimumWhiteBalanceTemperature(),Math.min(p.getMaximumWhiteBalanceTemperature(),old+step*100));
                    if(temp==old)return false;
                    p.setWhiteBalanceTemperature(temp);
                }
                return true;
        }
        return false;
    }

    @Override public boolean performClick() { super.performClick(); return true; }
    @Override public boolean onTouchEvent(MotionEvent e) {
        float x=e.getX(), y=e.getY();
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                if(!active()) return false;
                int cols=columns(), rows=6/cols;
                selected=Math.min(rows-1,Math.max(0,(int)(y/(getHeight()/(float)rows))))*cols
                        +Math.min(cols-1,Math.max(0,(int)(x/(getWidth()/(float)cols))));
                downX=lastX=x;downY=lastY=y;travel=0;dragged=false;
                getParent().requestDisallowInterceptTouchEvent(true);invalidate();return true;
            case MotionEvent.ACTION_MOVE:
                if(selected<0)return false;
                if(Math.abs(x-downX)>dp(6)||Math.abs(y-downY)>dp(6))dragged=true;
                float dx=x-lastX,dy=lastY-y;
                travel+=Math.abs(x-downX)>=Math.abs(y-downY)?dx:dy;
                lastX=x;lastY=y;
                int step=(int)(travel/dp(12));
                if(step!=0){
                    travel-=step*dp(12);
                    step=Math.max(-4,Math.min(4,step));
                    if(adjust(selected,step,false)){
                        dialPosition[selected]+=step*(float)Math.PI/16;
                        lastHaptic=MainUI.performHapticFeedback(this,lastHaptic);
                    }
                }
                invalidate();return true;
            case MotionEvent.ACTION_UP:
                if(selected>=0 && !dragged){
                    performClick();
                    if(adjust(selected,0,true))lastHaptic=MainUI.performHapticFeedback(this,lastHaptic);
                }
                // fall through
            case MotionEvent.ACTION_CANCEL:
                selected=-1;getParent().requestDisallowInterceptTouchEvent(false);invalidate();return true;
            default:return true;
        }
    }
}
