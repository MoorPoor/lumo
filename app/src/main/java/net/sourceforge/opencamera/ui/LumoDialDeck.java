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
    private final java.util.ArrayList<float[]> warnings = new java.util.ArrayList<>();
    private static final float IDLE = 0.45f;
    private float downX, downY, lastX, lastY, travel;
    private boolean dragged;
    private long lastHaptic;

    public LumoDialDeck(Context context, AttributeSet attrs) {
        super(context, attrs);
        activity = (MainActivity) context;
        density = getResources().getDisplayMetrics().density;
        setContentDescription("LUMO: ISO, shutter speed, aperture, exposure compensation, focus, white balance. Tap for auto or manual, drag to adjust.");
        setFocusable(true);
        setAlpha(IDLE);
    }

    private float dp(float v) { return v * density; }
    private boolean top() { return getId()==R.id.lumo_top_deck; }
    private int first() { return top()?0:split(activity); }
    public static boolean enabled(Context context,int id) {
        return android.preference.PreferenceManager.getDefaultSharedPreferences(context).getBoolean("lumo_show_dial_"+id,true);
    }
    public static boolean editing;
    private static int[] order(Context context) {
        String s=android.preference.PreferenceManager.getDefaultSharedPreferences(context).getString("lumo_dial_order","012345");
        int[] o=new int[6];
        for(int i=0;i<6;i++)o[i]=s.length()==6?s.charAt(i)-'0':i;
        return o;
    }
    /** How many dials belong to the top group. */
    private static int split(Context context) {
        return android.preference.PreferenceManager.getDefaultSharedPreferences(context).getInt("lumo_dial_top",2);
    }
    private static int dropRow=-1;
    private static boolean dropTop;
    public static int visibleCount(Context context,boolean top) {
        int n=0;
        int[] o=order(context);
        int split=split(context);
        for(int i=top?0:split;i<(top?split:6);i++)if(editing||enabled(context,o[i]))n++;
        if(editing)n++; // empty row as drop target
        return n;
    }
    private int count() { return visibleCount(activity,top()); }
    private int dialAt(int row) {
        int[] o=order(activity);
        for(int i=first();i<(top()?split(activity):6);i++)if((editing||enabled(activity,o[i]))&&row--==0)return o[i];
        return -1;
    }
    private int columns() { return 1; }
    private int rows() { return count()/columns(); }
    private float tickSpacing() { return dp(15); }
    private boolean active() {
        Preview p = activity.getPreview();
        MainUI ui = activity.getMainUI();
        return p != null && ui != null && p.getCameraController() != null
                && !p.isPreviewStarting() && !p.isVideo() && !p.isTakingPhoto() && !activity.isCameraInBackground()
                && !ui.inImmersiveMode() && !ui.popupIsOpen() && !ui.isExposureUIOpen()
                && activity.findViewById(R.id.settings).getVisibility() == View.VISIBLE;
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
        c.save();
        int rotation=activity.getLumoLabelRotation();
        // Keep the text centred on its original anchor while rotating its baseline.
        float pivot=y+(paint.ascent()+paint.descent())/2f;
        c.rotate(rotation,x,pivot);
        c.drawText(s,x,y,paint);
        c.restore();
    }
    private void fittedText(Canvas c,String s,float x,float cy,float size,float available,int color,boolean bold) {
        paint.setTypeface(Typeface.create("sans-serif-condensed",bold?Typeface.BOLD:Typeface.NORMAL));
        paint.setTextSize(size);
        float measured=paint.measureText(s);
        if(measured>available)size*=available/measured;
        paint.setTextSize(size);
        text(c,s,x,cy-(paint.ascent()+paint.descent())/2f,size,color,bold);
    }
    /** Small geometric symbols in the fixed right-hand end of each scale. */
    private void dialIcon(Canvas c,int id,float cx,float cy,int color) {
        c.save();
        c.translate(cx,cy);
        c.rotate(activity.getLumoLabelRotation());
        c.scale(dp(1),dp(1));
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.45f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        switch(id) {
            case 0: // sensor / sensitivity
                c.drawRoundRect(-7,-6,7,6,1,1,paint);
                for(int i=-4;i<=4;i+=4) {
                    c.drawLine(i,-9,i,-6,paint);
                    c.drawLine(i,6,i,9,paint);
                }
                c.drawRect(-3,-2,3,2,paint);
                break;
            case 1: // shutter time
                c.drawCircle(0,0,8,paint);
                c.drawLine(0,0,0,-5,paint);
                c.drawLine(0,0,4,2,paint);
                break;
            case 2: // iris blades
                c.drawCircle(0,0,8.5f,paint);
                for(int i=0;i<6;i++) {
                    c.save(); c.rotate(i*60);
                    c.drawLine(-2.2f,-8.2f,4.2f,2.4f,paint);
                    c.restore();
                }
                break;
            case 3: // exposure compensation
                c.drawRoundRect(-8,-8,8,8,2,2,paint);
                c.drawLine(-7,7,7,-7,paint);
                c.drawLine(-5,-3,-1,-3,paint);
                c.drawLine(-3,-5,-3,-1,paint);
                c.drawLine(1,3,5,3,paint);
                break;
            case 4: // focus brackets
                for(int i=0;i<4;i++) {
                    c.save();c.rotate(i*90);
                    c.drawLine(-8,-8,-3,-8,paint);
                    c.drawLine(-8,-8,-8,-3,paint);
                    c.restore();
                }
                c.drawCircle(0,0,2,paint);
                break;
            case 5: // white balance / daylight
                c.drawCircle(0,0,4,paint);
                for(int i=0;i<8;i++) {
                    c.save();c.rotate(i*45);
                    c.drawLine(0,-7,0,-9,paint);
                    c.restore();
                }
                break;
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeCap(Paint.Cap.BUTT);
        c.restore();
    }

    private String scaleValue(int id,int step,Preview p,CameraController c) {
        switch(id) {
            case 0: {
                int old=measuredISO(p,c), v=nextISO(p,old,step);
                return v==old && step!=0 ? "" : Integer.toString(v);
            }
            case 1: {
                long old=measuredTime(p,c),v=nextTime(p,old,step);
                return v==old && step!=0 ? "" : p.getExposureTimeString(v,false);
            }
            case 2: {
                float[] a=p.getSupportedApertures();
                if(a==null || a.length<2)return step==0?values[id]:"";
                int k=0;
                for(int j=1;j<a.length;j++)if(Math.abs(a[j]-currentAperture(c))<Math.abs(a[k]-currentAperture(c)))k=j;
                int n=k+step;
                return n<0||n>=a.length?"":String.format(Locale.US,"%.1f",a[n]);
            }
            case 3: {
                int v=p.getCurrentExposure()+step;
                return v<p.getMinimumExposure()||v>p.getMaximumExposure()?"":p.getExposureCompensationShortString(v);
            }
            case 4: {
                float f=c.getFocusDistance()+step*p.getMinimumFocusDistance()/40f;
                return f<0||f>p.getMinimumFocusDistance()?"":f<0.001f?"INF":String.format(Locale.US,"%.2fm",1f/f);
            }
            case 5: {
                int v=(manualWB()?c.getWhiteBalanceTemperature():5000)+step*100;
                return v<p.getMinimumWhiteBalanceTemperature()||v>p.getMaximumWhiteBalanceTemperature()?"":Integer.toString(v);
            }
        }
        return "";
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (active() && count()>0) {
            readValues();
            Preview p=activity.getPreview();
            CameraController camera=p.getCameraController();
            int cols=columns(), rows=rows();
            float w=getWidth()/(float)cols, h=getHeight()/(float)rows;
            for(int j=0;j<count();j++) {
                int i=dialAt(j);
                float x=(j%cols)*w, y=(j/cols)*h;
                float labelW=Math.min(dp(82),w*.30f), left=x+labelW, right=x+w-dp(34), center=(left+right)/2;
                if(editing) {
                    if(i>=0) drawEditRow(c,i,x,y,w,h);
                    else fittedText(c,"+",x+w/2,y+h/2,dp(20),h-dp(4),0xaaffffff,false);
                    if(dropRow==j && dropTop==top()) {
                        paint.setColor(AMBER);
                        c.drawRect(x+dp(4),y,x+w-dp(4),y+dp(3),paint);
                    }
                    continue;
                }
                if(warning(i)) { warnings.add(new float[]{x,y,w,h}); }
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(selected==i?0xf5302c26:0xeb151a1e);
                c.drawRoundRect(x+dp(2),y+dp(1),x+w-dp(2),y+h-dp(1),dp(6),dp(6),paint);
                boolean sideways=activity.getLumoLabelRotation()%180!=0;
                if(sideways) {
                    // Separate physical columns for title, mode and value; fit each to the row height.
                    fittedText(c,LABEL[i],x+labelW*.20f,y+h/2,dp(11),h-dp(6),0xffbbc3c8,true);
                    fittedText(c,modes[i],x+labelW*.46f,y+h/2,dp(9),h-dp(6),0xffbbc3c8,false);
                    fittedText(c,values[i],x+labelW*.77f,y+h/2,dp(13),h-dp(6),adjustable[i]?AMBER:0xff9ca4a7,true);
                } else {
                    text(c,LABEL[i]+"  "+modes[i],x+labelW/2,y+dp(13),dp(9),0xffbbc3c8,true);
                    text(c,values[i],x+labelW/2,y+h-dp(7),dp(13),adjustable[i]?AMBER:0xff9ca4a7,true);
                }
                c.save();
                c.clipRect(left,y+dp(2),right,y+h-dp(2));
                if(adjustable[i]){
                    float offset=selected==i?travel:0;
                    int ticks=(int)((right-left)/tickSpacing()/2)+2;
                    for(int k=-ticks;k<=ticks;k++){
                        String label=scaleValue(i,k,p,camera);
                        if(label.isEmpty())continue;
                        float xx=center+k*tickSpacing()+offset;
                        boolean major=k%3==0||i==2;
                        float alpha=Math.min(1f,Math.min((xx-left)/dp(18),(right-xx)/dp(18)));
                        paint.setColor(major?0xffe6e9ea:0xffa4adb1);
                        paint.setAlpha((int)(255*Math.max(0,alpha)));
                        paint.setStrokeWidth(dp(major?1.8f:1f));
                        c.drawLine(xx,y+dp(4),xx,y+dp(sideways?(major?13:10):(major?22:16)),paint);
                        if(major && k!=0) {
                            if(sideways)fittedText(c,label,xx,y+dp(14)+(h-dp(16))/2,dp(9),h-dp(17),0xffabb5ba,false);
                            else text(c,label,xx,y+h-dp(4),dp(9),0xffabb5ba,false);
                        }
                    }
                    paint.setColor(AMBER);paint.setStrokeWidth(dp(2.5f));
                    c.drawLine(center,y+dp(3),center,y+dp(25),paint);
                } else {
                    fittedText(c,modes[i].equals("M LOCK")?"M LOCK":modes[i],center,y+h/2,dp(11),sideways?h-dp(6):right-left,0xff939da1,false);
                }
                c.restore();
                paint.setColor(0xff3d464b);
                paint.setStrokeWidth(dp(1));
                c.drawLine(right+dp(3),y+dp(8),right+dp(3),y+h-dp(8),paint);
                dialIcon(c,i,x+w-dp(17),y+h/2,adjustable[i]?0xffcad1d4:0xff7c858a);
            }
        }
        if(getWindowVisibility()==VISIBLE && isShown())postInvalidateDelayed(250);
        if(!warnings.isEmpty()) {
            if((System.currentTimeMillis()/500)%2==0) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(3));
                paint.setColor(0xfff44336);
                for(float[] r:warnings) c.drawRoundRect(r[0]+dp(3),r[1]+dp(2),r[0]+r[2]-dp(3),r[1]+r[3]-dp(2),dp(6),dp(6),paint);
                paint.setStyle(Paint.Style.FILL);
            }
            warnings.clear();
            postInvalidateDelayed(500);
        }
    }

    private void drawEditRow(Canvas c,int i,float x,float y,float w,float h) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(selected==i?0xf5302c26:0xeb151a1e);
        c.drawRoundRect(x+dp(2),y+dp(1),x+w-dp(2),y+h-dp(1),dp(6),dp(6),paint);
        fittedText(c,"\u2261",x+dp(24),y+h/2,dp(24),dp(36),0xffcad1d4,true);
        fittedText(c,LABEL[i],x+w/2,y+h/2,dp(14),h-dp(6),enabled(activity,i)?AMBER:0xff7c858a,true);
        fittedText(c,enabled(activity,i)?"\u2611":"\u2610",x+w-dp(24),y+h/2,dp(22),dp(36),0xffe6e9ea,false);
    }
    /** Edit mode: tick box on the right, otherwise drag and drop to any place in either group. */
    private boolean editTouch(MotionEvent e) {
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN) {
            if(count()==0)return false;
            int i=dialAt(Math.min(count()-1,Math.max(0,(int)(e.getY()/(getHeight()/(float)count())))));
            selected=-1;
            dropRow=-1;
            if(i>=0 && e.getX()>getWidth()-dp(56)) {
                android.preference.PreferenceManager.getDefaultSharedPreferences(activity).edit()
                        .putBoolean("lumo_show_dial_"+i,!enabled(activity,i)).apply();
            }
            else selected=i;
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        else if(action==MotionEvent.ACTION_MOVE && selected>=0) {
            dropRow=-1;
            for(int id:new int[]{R.id.lumo_top_deck,R.id.lumo_dial_deck}) {
                LumoDialDeck deck=(LumoDialDeck)activity.findViewById(id);
                int[] pos=new int[2];
                deck.getLocationOnScreen(pos);
                float dy=e.getRawY()-pos[1];
                if(dy<0||dy>=deck.getHeight()||deck.count()==0)continue;
                dropTop=deck.top();
                dropRow=(int)(dy/(deck.getHeight()/(float)deck.count()));
            }
        }
        else if(action==MotionEvent.ACTION_UP && selected>=0 && dropRow>=0) {
            move(selected,dropTop,dropRow);
            selected=-1;
            dropRow=-1;
            activity.getMainUI().layoutUI();
        }
        else if(action!=MotionEvent.ACTION_MOVE) {
            selected=-1;
            dropRow=-1;
        }
        activity.findViewById(R.id.lumo_top_deck).invalidate();
        activity.findViewById(R.id.lumo_dial_deck).invalidate();
        return true;
    }
    private void move(int dial,boolean toTop,int row) {
        int[] o=order(activity);
        int split=split(activity);
        java.util.ArrayList<Integer> a=new java.util.ArrayList<>(), b=new java.util.ArrayList<>();
        for(int k=0;k<6;k++) (k<split?a:b).add(o[k]);
        a.remove(Integer.valueOf(dial));
        b.remove(Integer.valueOf(dial));
        java.util.ArrayList<Integer> target=toTop?a:b;
        target.add(Math.min(row,target.size()),dial);
        StringBuilder s=new StringBuilder();
        for(int v:a)s.append(v);
        for(int v:b)s.append(v);
        android.preference.PreferenceManager.getDefaultSharedPreferences(activity).edit()
                .putString("lumo_dial_order",s.toString()).putInt("lumo_dial_top",a.size()).apply();
    }

    /** ISO (dial 0): noisy from 3200. TIME (dial 1): risk of shake from 1/15 s. */
    private boolean warning(int dial) {
        net.sourceforge.opencamera.cameracontroller.CameraController c=activity.getPreview().getCameraController();
        if(c==null)return false;
        if(dial==0)return c.captureResultHasIso()&&c.captureResultIso()>=3200;
        if(dial==1)return c.captureResultHasExposureTime()&&c.captureResultExposureTime()>=66000000L;
        return false;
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
        if(!active() || count()==0) return false;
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
        if( editing ) return editTouch(e);
        int action = e.getActionMasked();
        if( action == MotionEvent.ACTION_DOWN && active() ) {
            animate().cancel();
            setAlpha(1f);
        }
        else if( action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL )
            animate().alpha(IDLE).setStartDelay(2000).setDuration(400);
        float x=e.getX(), y=e.getY();
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                if(!active() || count()==0) return false;
                int cols=columns(), rows=rows();
                selected=dialAt(Math.min(rows-1,Math.max(0,(int)(y/(getHeight()/(float)rows)))));
                downX=lastX=x;downY=lastY=y;travel=0;dragged=false;
                getParent().requestDisallowInterceptTouchEvent(true);invalidate();return true;
            case MotionEvent.ACTION_MOVE:
                if(selected<0)return false;
                if(Math.abs(x-downX)>dp(6)||Math.abs(y-downY)>dp(6))dragged=true;
                float dx=x-lastX,dy=lastY-y;
                travel+=dx;
                lastX=x;lastY=y;
                int step=(int)(travel/tickSpacing());
                if(step!=0){
                    travel-=step*tickSpacing();
                    step=-step;
                    if(adjust(selected,step,false)){
                        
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
                selected=-1;travel=0;getParent().requestDisallowInterceptTouchEvent(false);invalidate();return true;
            default:return true;
        }
    }
}

