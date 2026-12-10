package org.lemuroid.validation;
import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.*;
import java.lang.reflect.*;
import java.util.*;
import java.io.*;
import org.json.*;

/** In-memory theme switches only. No preference edits, ROM launch, download or deletion. */
public final class TVGridLockProbe extends Instrumentation {
 Activity activity;
 boolean nativeOnly;
 Field prefsField; Object originalPrefs;
 final List<String> checks=new ArrayList<>();
 void check(boolean value,String label){if(!value)throw new AssertionError(label);checks.add(label);}
 Field field(String name)throws Exception{Field f=activity.getClass().getDeclaredField(name);f.setAccessible(true);return f;}
 void state(String name,String value)throws Exception{
  Object s=field(name).get(activity);Method get=s.getClass().getMethod("getValue");get.setAccessible(true);
  Object previous=get.invoke(s);Object next=Enum.valueOf((Class)previous.getClass(),value);
  Method set=s.getClass().getMethod("setValue",Object.class);set.setAccessible(true);set.invoke(s,next);
 }
 void key(int key){long press=SystemClock.uptimeMillis();sendKeySync(new KeyEvent(press,press,KeyEvent.ACTION_DOWN,key,0,0,-1,0,0,InputDevice.SOURCE_GAMEPAD));sendKeySync(new KeyEvent(press,SystemClock.uptimeMillis(),KeyEvent.ACTION_UP,key,0,0,-1,0,0,InputDevice.SOURCE_GAMEPAD));waitForIdleSync();SystemClock.sleep(80);}
 void settle(){waitForIdleSync();SystemClock.sleep(1100);}
 String text(AccessibilityNodeInfo n,int depth){if(n==null||depth==0)return "";StringBuilder b=new StringBuilder();if(n.getText()!=null)b.append(n.getText());for(int i=0;i<n.getChildCount();i++)b.append(' ').append(text(n.getChild(i),depth-1));return b.toString();}
 void nativeGridFocus(String label){runOnMainSync(()->{try{View v=activity.getCurrentFocus();Class<?> grid=Class.forName("androidx.leanback.widget.BaseGridView");String name=v==null?"null":v.getClass().getSimpleName();boolean inside=false;for(View n=v;n!=null;n=n.getParent() instanceof View?(View)n.getParent():null)if(grid.isInstance(n))inside=true;check(inside,label+" actual focus in native grid: "+name);}catch(Exception e){throw new RuntimeException(e);}});}
 void noHeader(String label){AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();check(root!=null,label+" window exists");AccessibilityNodeInfo focus=root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);if(focus!=null){Rect r=new Rect(),all=new Rect();focus.getBoundsInScreen(r);root.getBoundsInScreen(all);String t=text(focus,3).trim();check(!(r.height()<all.height()/3&&(t.equals("Todos")||t.equals("Recentes")||t.equals("Favoritos")||t.contains("Opções"))),label+" remains outside header/options: "+t);}else checks.add(label+" no header focus exposed");}
 View byId(String name){return activity.findViewById(getTargetContext().getResources().getIdentifier(name,"id",getTargetContext().getPackageName()));}
 void screenshot(String name)throws Exception{Bitmap b=getUiAutomation().takeScreenshot();try(FileOutputStream f=new FileOutputStream(new File(getTargetContext().getFilesDir(),name))){b.compress(Bitmap.CompressFormat.PNG,100,f);}finally{b.recycle();}}
 public void onCreate(Bundle args){super.onCreate(args);nativeOnly=args!=null&&"true".equals(args.getString("nativeOnly"));start();}
 public void onStart(){Bundle result=new Bundle();try{
  String component="com.swordfish.lemuroid.app.tv.main.MainTVActivity";
  activity=startActivitySync(new Intent(Intent.ACTION_MAIN).setClassName(getTargetContext(),component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  ActivityMonitor monitor=addMonitor(component,null,false);runOnMainSync(()->activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));Activity rotated=monitor.waitForActivityWithTimeout(2000);if(rotated!=null)activity=rotated;removeMonitor(monitor);
  Class<?> manager=Class.forName("com.swordfish.lemuroid.app.shared.hub.HubConfigManager");Object config=manager.getField("INSTANCE").get(null);Object themeBefore=manager.getMethod("getActiveTheme",Context.class).invoke(config,getTargetContext());
  runOnMainSync(()->{try{state("activeHubSection","PLAY");Method m=activity.getClass().getDeclaredMethod("applyFrontendThemeMode");m.setAccessible(true);m.invoke(activity);byId("nav_host_fragment").setVisibility(View.GONE);byId("tv_themed_compose").setVisibility(View.VISIBLE);byId("tv_themed_compose").setFocusable(true);((android.view.ViewGroup)byId("tv_themed_compose")).setDescendantFocusability(android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS);}catch(Exception e){throw new RuntimeException(e);}});
  for(String theme:(nativeOnly?new String[]{}:new String[]{"NETFLIX","LOCADORA","CONSOLE","TV","RETRO_80_90","ROCKSTAR","THRASH_METAL","THREE_D"})){
   runOnMainSync(()->{try{state("activeFrontendTheme",theme);byId("tv_themed_compose").requestFocus();}catch(Exception e){throw new RuntimeException(e);}});settle();
   long readyUntil=SystemClock.uptimeMillis()+20000;
   while(SystemClock.uptimeMillis()<readyUntil&&!text(getUiAutomation().getRootInActiveWindow(),14).contains("Opções"))SystemClock.sleep(200);
   check(text(getUiAutomation().getRootInActiveWindow(),14).contains("Opções"),theme+" browsing UI loaded");
   for(int i=0;i<8;i++)key(KeyEvent.KEYCODE_DPAD_UP);noHeader(theme+" Up boundary");
   key(KeyEvent.KEYCODE_DPAD_LEFT);key(KeyEvent.KEYCODE_DPAD_RIGHT);noHeader(theme+" horizontal movement");
  }
  screenshot("tv-grid-lock-themed.png");
  runOnMainSync(()->{try{
    Class<?> helper=Class.forName("com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper");
    prefsField=helper.getDeclaredField("cachedPrefs");prefsField.setAccessible(true);originalPrefs=prefsField.get(null);
    String themeKey=getTargetContext().getString(getTargetContext().getResources().getIdentifier("pref_key_frontend_theme","string",getTargetContext().getPackageName()));
    Object proxy=Proxy.newProxyInstance(getTargetContext().getClassLoader(),new Class[]{SharedPreferences.class},(o,m,args)->{
      if(m.getName().equals("getString")&&themeKey.equals(args[0]))return "default";
      return m.invoke(originalPrefs,args);
    });
    prefsField.set(null,proxy);
    Method apply=activity.getClass().getDeclaredMethod("applyFrontendThemeMode");apply.setAccessible(true);apply.invoke(activity);
  }catch(Exception e){throw new RuntimeException(e);}});settle();
  SystemClock.sleep(4000);
  runOnMainSync(()->{try{
    Object fm=activity.getClass().getMethod("getSupportFragmentManager").invoke(activity);
    Object host=fm.getClass().getMethod("findFragmentById",int.class).invoke(fm,getTargetContext().getResources().getIdentifier("nav_host_fragment","id",getTargetContext().getPackageName()));
    Object child=host.getClass().getMethod("getChildFragmentManager").invoke(host);
    Object page=child.getClass().getMethod("getPrimaryNavigationFragment").invoke(child);
    checks.add("Native page: "+page);
    Method current=activity.getClass().getDeclaredMethod("nativeLibraryPage");current.setAccessible(true);checks.add("Native routing page: "+current.invoke(activity));
  }catch(Exception e){checks.add("Native diagnostics: "+e);}});
  for(int i=0;i<8;i++)key(KeyEvent.KEYCODE_DPAD_UP);noHeader("Essential Up boundary");nativeGridFocus("Essential Up boundary");
  key(KeyEvent.KEYCODE_BUTTON_START);settle();check(text(getUiAutomation().getRootInActiveWindow(),8).contains("Opções · Jogar"),"Essential Start opens utility actions");
  key(KeyEvent.KEYCODE_BUTTON_B);settle();check(!text(getUiAutomation().getRootInActiveWindow(),8).contains("Opções · Jogar"),"Essential B closes utility actions");
  key(KeyEvent.KEYCODE_BUTTON_R1);key(KeyEvent.KEYCODE_BUTTON_L1);noHeader("Essential section shortcuts");nativeGridFocus("Essential section shortcuts");screenshot("tv-grid-lock-essential.png");
  if(prefsField!=null){prefsField.set(null,originalPrefs);prefsField=null;}
  check(themeBefore.equals(manager.getMethod("getActiveTheme",Context.class).invoke(config,getTargetContext())),"Persistent theme remains unchanged");
  JSONObject evidence=new JSONObject().put("checks",new JSONArray(checks));try(FileOutputStream f=new FileOutputStream(new File(getTargetContext().getFilesDir(),"tv-grid-lock-probe.json"))){f.write(evidence.toString(2).getBytes("UTF-8"));}
  result.putString("result","PASS "+checks.size()+" checks; virtual keys; no ROM operations");finish(0,result);
 }catch(Throwable e){result.putString("error",android.util.Log.getStackTraceString(e));result.putString("checks",checks.toString());try{screenshot("tv-grid-lock-failure.png");}catch(Exception ignored){}finish(1,result);}finally{try{if(prefsField!=null)prefsField.set(null,originalPrefs);}catch(Exception ignored){}if(activity!=null)runOnMainSync(()->activity.finish());}}
}
