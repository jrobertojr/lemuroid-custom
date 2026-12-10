package org.lemuroid.validation;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.os.*;
import android.view.*;
import android.webkit.WebView;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;

/** Real packaged WebView and native key bridge; never downloads/deletes a ROM or changes settings. */
public final class LocadoraGridLockProbe extends Instrumentation {
    Activity activity;
    WebView web;
    final List<String> checks = new ArrayList<>();
    void check(boolean ok,String message) { if(!ok)throw new AssertionError(message);checks.add(message); }
    String eval(String expression) throws Exception {
        CountDownLatch done=new CountDownLatch(1);AtomicReference<String> result=new AtomicReference<>();
        runOnMainSync(()->web.evaluateJavascript(expression,value->{result.set(value);done.countDown();}));
        if(!done.await(8,TimeUnit.SECONDS))throw new AssertionError("WebView evaluation timeout");
        Object value=new JSONTokener(result.get()).nextValue();
        return value instanceof String?(String)value:String.valueOf(value);
    }
    JSONObject state() throws Exception {
        return new JSONObject(eval("(function(){function box(e){if(!e)return null;var r=e.getBoundingClientRect();return {x:r.x,y:r.y,right:r.right,bottom:r.bottom,w:r.width,h:r.height};}var g=document.getElementById('tv-game-grid'),a=document.activeElement,s=document.getElementById('sidebar'),u=document.getElementById('utility-modal'),m=document.getElementById('game-modal');return JSON.stringify({mode:document.documentElement.dataset.mode,width:innerWidth,height:innerHeight,bridge:!!window.__lemuroidNativeKeyBridge,cards:g?g.querySelectorAll('[data-tv-game-idx]').length:0,columns:g?getComputedStyle(g).gridTemplateColumns.split(' ').length:0,grid:box(g),first:g?box(g.querySelector('[data-tv-game-idx]')):null,footer:box(document.getElementById('tv-prompt-bar')),storage:box(document.getElementById('storage-status')),header:box(document.getElementById('tv-status-bar')),key:a&&a.dataset?a.dataset.tvGameKey||'':'',action:a&&a.dataset?a.dataset.utilAction||'':'',utilityOpen:u?!u.classList.contains('hidden'):false,utilityTitle:(document.getElementById('utility-modal-title')||{}).textContent||'',gameOpen:m?!m.classList.contains('hidden'):false,sidebarOpen:s?s.classList.contains('is-open'):false});})()"));
    }
    interface Condition { boolean matches(JSONObject s) throws Exception; }
    JSONObject await(Condition condition,String label) throws Exception {
        long until=SystemClock.uptimeMillis()+20000;JSONObject last=null;
        while(SystemClock.uptimeMillis()<until) {
            last=state();if(condition.matches(last))return last;SystemClock.sleep(120);
        }
        throw new AssertionError(label+": "+last);
    }
    void key(int code) { sendKeyDownUpSync(code);waitForIdleSync();SystemClock.sleep(200); }
    void image(String name) throws Exception {
        Bitmap b=getUiAutomation().takeScreenshot();if(b==null)throw new AssertionError("Screenshot missing");
        try(FileOutputStream f=new FileOutputStream(new File(getTargetContext().getFilesDir(),name))){b.compress(Bitmap.CompressFormat.PNG,100,f);}finally{b.recycle();}
    }
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try {
            String component="com.swordfish.lemuroid.app.shared.hub.LocadoraWebActivity";
            activity=startActivitySync(new Intent(Intent.ACTION_MAIN).setClassName(getTargetContext(),component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Instrumentation.ActivityMonitor monitor=addMonitor(component,null,false);
            runOnMainSync(()->activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
            Activity rotated=monitor.waitForActivityWithTimeout(2000);if(rotated!=null)activity=rotated;removeMonitor(monitor);
            Field field=activity.getClass().getDeclaredField("webView");field.setAccessible(true);web=(WebView)field.get(activity);
            if(web==null)throw new AssertionError("Packaged WebView missing");
            Class<?> manager=Class.forName("com.swordfish.lemuroid.app.shared.hub.HubConfigManager");Object config=manager.getField("INSTANCE").get(null);
            Object theme=manager.getMethod("getActiveTheme",Context.class).invoke(config,getTargetContext());
            JSONObject ready=await(s->s.optString("mode").equals("tv")&&s.optBoolean("bridge")&&s.optInt("cards")>0,"TV ready");
            check(true,"Packaged TV catalogue and native key bridge are ready");
            int width=ready.getInt("width"),expected=width>=1000?5:width>=700?4:3;
            check(ready.getInt("columns")==expected,"Responsive column count matches actual WebView width");
            check(ready.getJSONObject("footer").getDouble("bottom")<=ready.getInt("height")+1,"Footer fits the actual viewport");
            JSONObject storage=ready.getJSONObject("storage");
            check(storage.getDouble("y")>=0&&storage.getDouble("w")>0&&storage.getDouble("bottom")<=ready.getJSONObject("header").getDouble("bottom")+1,"Storage fits inside the permanent header");
            check(ready.getJSONObject("first").getDouble("bottom")<=ready.getJSONObject("grid").getDouble("bottom")+1,"First card fits without clipping");
            // Enter keyboard/controller focus mode without activating anything.
            key(KeyEvent.KEYCODE_DPAD_DOWN);
            JSONObject origin=await(s->!s.optString("key").isEmpty(),"Game focus");String originKey=origin.getString("key");
            key(KeyEvent.KEYCODE_BUTTON_X);
            await(s->s.optBoolean("utilityOpen")&&s.optString("utilityTitle").equals("Menu da Locadora")&&s.optString("action").equals("open-library"),"Native X Menu");
            check(true,"Native X opens Menu focused on Library");
            key(KeyEvent.KEYCODE_BUTTON_B);await(s->!s.optBoolean("utilityOpen")&&s.optString("key").equals(originKey),"Menu Back origin");
            check(true,"Native B returns from Menu to the same game");
            key(KeyEvent.KEYCODE_BUTTON_X);await(s->s.optString("action").equals("open-library"),"Menu focus");
            key(KeyEvent.KEYCODE_DPAD_DOWN);key(KeyEvent.KEYCODE_DPAD_DOWN);key(KeyEvent.KEYCODE_BUTTON_A);
            await(s->s.optBoolean("sidebarOpen")&&!s.optBoolean("utilityOpen"),"Settings sidebar");
            key(KeyEvent.KEYCODE_BUTTON_B);await(s->!s.optBoolean("sidebarOpen")&&s.optString("key").equals(originKey),"Settings Back origin");
            check(true,"Settings opens as a separate layer and B preserves game origin");
            key(KeyEvent.KEYCODE_BUTTON_A);await(s->s.optBoolean("gameOpen"),"Game details");
            key(KeyEvent.KEYCODE_BUTTON_B);JSONObject finishState=await(s->!s.optBoolean("gameOpen")&&s.optString("key").equals(originKey),"Details Back origin");
            check(true,"A opens details and B returns without downloading");
            check(theme.equals(manager.getMethod("getActiveTheme",Context.class).invoke(config,getTargetContext())),"Theme preference is preserved");
            for(int i=0;i<12;i++)key(KeyEvent.KEYCODE_DPAD_UP);
            check("true".equals(eval("!!document.activeElement.closest('#tv-game-grid')")),"Repeated Up remains inside catalogue grid");
            for(int i=0;i<12;i++)key(KeyEvent.KEYCODE_DPAD_DOWN);
            for(int i=0;i<8;i++)key(KeyEvent.KEYCODE_DPAD_RIGHT);
            check("true".equals(eval("!!document.activeElement.closest('#tv-game-grid')")),"Down/right boundary remains inside catalogue grid");
            image("locadora-layout-probe.png");
            JSONObject evidence=new JSONObject().put("initial",ready).put("final",finishState).put("checks",new JSONArray(checks));
            try(FileOutputStream f=new FileOutputStream(new File(getTargetContext().getFilesDir(),"locadora-layout-probe.json"))){f.write(evidence.toString(2).getBytes("UTF-8"));}
            result.putString("result","PASS "+checks.size()+" checks; real packaged WebView; virtual native keys; no download/delete/settings changes");
            result.putString("checks",checks.toString());finish(0,result);
        }catch(Throwable e){
            try{image("locadora-layout-failure.png");}catch(Exception ignored){}
            result.putString("error",android.util.Log.getStackTraceString(e));result.putString("checks",checks.toString());finish(1,result);
        }finally{if(activity!=null)runOnMainSync(()->activity.finish());}
    }
}
