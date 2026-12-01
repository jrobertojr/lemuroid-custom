package org.lemuroid.validation;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Real core/shader/surface smoke, using cached ROMs and isolated SRAM/system directories.
 * Never launches GameService/GameLoader, changes preferences, or writes the player's saves.
 * Run one core/profile per instrumentation process because LibretroDroid has a native singleton.
 */
public class ProfileRenderingProbe extends Instrumentation {
    Bundle args;
    Activity activity;
    SurfaceView view;
    ClassLoader loader;
    SharedPreferences prefs;
    Map<String,?> before;
    File output;
    Object profile;
    Object core;
    Object system;
    Class<?> cls(String name) throws Exception { return loader.loadClass(name); }
    Object singleton(String name) throws Exception { return cls(name).getField("INSTANCE").get(null); }
    Object value(String type, String name) throws Exception { return Enum.valueOf((Class)cls(type),name); }
    Object call(Object obj, String name, Object... args) throws Exception {
        for(Method m:obj.getClass().getMethods()) if(m.getName().equals(name) && m.getParameterTypes().length==args.length) return m.invoke(obj,args);
        throw new NoSuchMethodException(name);
    }
    void check(boolean ok,String why){ if(!ok)throw new AssertionError(why); }
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);args=arguments;start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try {
            loader=getTargetContext().getClassLoader();
            String mode=args.getString("profile","BALANCED");
            String coreName=args.getString("core","SNES9X");
            String dbName=coreName.equals("SNES9X")?"snes":"md";
            profile=value("com.swordfish.lemuroid.lib.preferences.PerformanceProfile",mode);
            core=value("com.swordfish.lemuroid.lib.library.CoreID",coreName);
            system=value("com.swordfish.lemuroid.lib.library.SystemID",coreName.equals("SNES9X")?"SNES":"GENESIS");
            prefs=(SharedPreferences)call(singleton("com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper"),"getSharedPreferences",getTargetContext());
            before=new HashMap<>(prefs.getAll());
            output=new File(getTargetContext().getCacheDir(),"profile-render-probe/"+coreName+"/"+mode);
            output.mkdirs();
            File rom=new File(getTargetContext().getCacheDir(),args.getString("rom",coreName.equals("SNES9X")?"storage-framework-games/snes/Goof Troop (USA).smc":"storage-framework-games/md/Streets of Rage 2 (USA).bin"));
            File library=new File(getTargetContext().getFilesDir(),"cores/1.17.0/"+call(core,"getLibretroFileName"));
            check(rom.isFile()&&library.isFile(),"Missing cached ROM or core");
            Intent intent=new Intent(Intent.ACTION_MAIN).setClassName(getTargetContext(),"com.swordfish.lemuroid.app.mobile.feature.main.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity=startActivitySync(intent);
            SystemClock.sleep(2200);
            Object data=cls("com.swordfish.libretrodroid.GLRetroViewData").getConstructor(Context.class).newInstance(activity);
            call(data,"setCoreFilePath",library.getAbsolutePath());
            call(data,"setGameFilePath",rom.getAbsolutePath());
            File isolated=new File(output,"isolated-saves");isolated.mkdirs();
            call(data,"setSavesDirectory",isolated.getAbsolutePath());
            call(data,"setSystemDirectory",isolated.getAbsolutePath());
            call(data,"setSkipDuplicateFrames",true);
            List<?> options=(List<?>)call(singleton("com.swordfish.lemuroid.lib.preferences.PerformanceProfileManager"),"getCoreOverridesForProfile",profile,system,core);
            Class<?> variable=cls("com.swordfish.libretrodroid.Variable");
            Object vars=Array.newInstance(variable,options.size());
            for(int i=0;i<options.size();i++)Array.set(vars,i,variable.getConstructor(String.class,String.class).newInstance(call(options.get(i),"getKey"),call(options.get(i),"getValue")));
            call(data,"setVariables",vars);
            Object policy=call(cls("com.swordfish.lemuroid.app.shared.game.GameRenderingPolicy").getField("Companion").get(null),"forProfile",profile);
            Object gameSystem=call(cls("com.swordfish.lemuroid.lib.library.GameSystem").getField("Companion").get(null),"findById",dbName);
            Object shader=call(singleton("com.swordfish.lemuroid.app.shared.game.ShaderChooser"),"getShaderForSystem",activity,call(policy,"getHdMode"),call(policy,"getHdQuality"),call(policy,"getScreenFilter"),gameSystem);
            call(data,"setShader",shader);
            runOnMainSync(()->{try{
                view=(SurfaceView)cls("com.swordfish.libretrodroid.GLRetroView").getConstructor(Context.class,data.getClass()).newInstance(activity,data);
                call(singleton("com.swordfish.lemuroid.app.shared.game.GameSurfaceBudget"),"attach",view,profile,core);
                call(view,"onCreate",activity);
                FrameLayout container=new FrameLayout(activity);container.setBackgroundColor(Color.BLACK);
                container.addView(view,new FrameLayout.LayoutParams(-1,-1));activity.setContentView(container);
                // GLRetroView reads the Activity lifecycle to resume the actual native core.
            }catch(Exception e){throw new RuntimeException(e);}});
            SystemClock.sleep(3500);
            // Skip title intros using the libretro START input; these are probe-only sessions.
            call(view,"sendKeyEvent",KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BUTTON_START,0);
            SystemClock.sleep(80);
            call(view,"sendKeyEvent",KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BUTTON_START,0);
            SystemClock.sleep(1800);
            Bitmap first=capture("first.png");
            check(hasPicture(first),"Core/shader produced a blank frame");
            byte[] state=(byte[])call(view,"serializeState",true);
            check(state!=null&&state.length>0,"Core did not serialize");
            check((Boolean)call(view,"unserializeState",state,true),"Core did not restore");
            // Same View and native core must survive buffer resize / normal lifecycle suspension.
            runOnMainSync(()->{try{call(view,"onPause");}catch(Exception e){throw new RuntimeException(e);}});
            SystemClock.sleep(250);
            runOnMainSync(()->{try{call(view,"onResume");}catch(Exception e){throw new RuntimeException(e);}});
            SystemClock.sleep(1000);
            Bitmap resumed=capture("resumed.png");check(hasPicture(resumed),"Blank frame after resume/state restore");
            android.graphics.Rect buffer=view.getHolder().getSurfaceFrame();
            check(view.getWidth()>0 && view.getHeight()>0,"Missing layout");
            if(mode.equals("MAX_PERFORMANCE")) check(buffer.width()<=1280&&buffer.height()<=1280&&buffer.width()*buffer.height()<=1280*720,"Surface budget not applied");
            check(before.equals(prefs.getAll()),"Persistent preferences changed during isolated probe");
            result.putString("report","PASS core="+coreName+" profile="+mode+" shader="+shader.getClass().getSimpleName()+" view="+view.getWidth()+"x"+view.getHeight()+" surface="+buffer.width()+"x"+buffer.height()+" stateBytes="+state.length+" prefsUnchanged=true output="+output);
            result.putInt("stateBytes",state.length);
            first.recycle();resumed.recycle();
            runOnMainSync(()->{try{call(view,"onPause");call(view,"onDestroy");activity.setContentView(new FrameLayout(activity));}catch(Exception e){throw new RuntimeException(e);}});
            finish(Activity.RESULT_OK,result);
        }catch(Throwable t){result.putString("failure",android.util.Log.getStackTraceString(t));finish(Activity.RESULT_CANCELED,result);}
    }
    Bitmap capture(String name)throws Exception{
        android.graphics.Rect bounds=view.getHolder().getSurfaceFrame();
        Bitmap b=Bitmap.createBitmap(bounds.width(),bounds.height(),Bitmap.Config.ARGB_8888);
        CountDownLatch ready=new CountDownLatch(1);int[] code={-1};
        PixelCopy.request(view,b,(c)->{code[0]=c;ready.countDown();},new Handler(Looper.getMainLooper()));
        check(ready.await(8,TimeUnit.SECONDS)&&code[0]==PixelCopy.SUCCESS,"PixelCopy failed: "+code[0]);
        try(FileOutputStream stream=new FileOutputStream(new File(output,name))){b.compress(Bitmap.CompressFormat.PNG,100,stream);}
        return b;
    }
    boolean hasPicture(Bitmap b){
        int first=b.getPixel(b.getWidth()/2,b.getHeight()/2);int different=0;
        for(int y=0;y<b.getHeight();y+=Math.max(1,b.getHeight()/80))for(int x=0;x<b.getWidth();x+=Math.max(1,b.getWidth()/80))if(b.getPixel(x,y)!=first)different++;
        return different>50;
    }
}
