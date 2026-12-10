package org.lemuroid.validation;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.*;
import java.lang.reflect.*;
import java.util.*;
import org.json.*;
import java.io.*;

/** Uses an in-memory preference proxy. No ROM, save or persisted setting is changed. */
public final class RomFolderProbe extends Instrumentation {
 Activity activity; Field cached; Object original; SharedPreferences proxy;
 Map<String,Object> memory; List<String> checks=new ArrayList<>();
 Class<?> type(String name)throws Exception{return Class.forName(name);}
 Object singleton(String name)throws Exception{return type(name).getField("INSTANCE").get(null);}
 void check(boolean value,String label){if(!value)throw new AssertionError(label);checks.add(label);}
 void main(Runnable r){runOnMainSync(r);waitForIdleSync();SystemClock.sleep(900);}
 String text(AccessibilityNodeInfo node){if(node==null)return "";StringBuilder s=new StringBuilder();if(node.getText()!=null)s.append(node.getText());for(int i=0;i<node.getChildCount();i++)s.append(' ').append(text(node.getChild(i)));return s.toString();}
 boolean click(AccessibilityNodeInfo node,String label){if(node==null)return false;if(node.getText()!=null&&node.getText().toString().equalsIgnoreCase(label)){AccessibilityNodeInfo target=node;while(target!=null){if(target.isClickable())return target.performAction(AccessibilityNodeInfo.ACTION_CLICK);target=target.getParent();}}for(int i=0;i<node.getChildCount();i++)if(click(node.getChild(i),label))return true;return false;}
 void click(String label){check(click(getUiAutomation().getRootInActiveWindow(),label),"click "+label);waitForIdleSync();SystemClock.sleep(300);}
 SharedPreferences.Editor editor(){final Map<String,Object> put=new HashMap<>();final Set<String> remove=new HashSet<>();return (SharedPreferences.Editor)Proxy.newProxyInstance(getTargetContext().getClassLoader(),new Class[]{SharedPreferences.Editor.class},(p,m,a)->{
  String n=m.getName();if(n.equals("commit")||n.equals("apply")){for(String k:remove)memory.remove(k);memory.putAll(put);return n.equals("commit")?true:null;}
  if(n.equals("remove")){remove.add((String)a[0]);return p;}if(n.equals("clear")){remove.addAll(memory.keySet());return p;}
  if(n.startsWith("put")){put.put((String)a[0],a[1]);return p;}return null;
 });}
 void installProxy()throws Exception{
  Object helper=singleton("com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper");
  helper.getClass().getMethod("getSharedPreferences",Context.class).invoke(helper,activity);
  cached=helper.getClass().getDeclaredField("cachedPrefs");cached.setAccessible(true);original=cached.get(null);
  memory=new HashMap<>(((SharedPreferences)original).getAll());
  proxy=(SharedPreferences)Proxy.newProxyInstance(getTargetContext().getClassLoader(),new Class[]{SharedPreferences.class},(p,m,a)->{
   String n=m.getName();if(n.equals("getAll"))return new HashMap<>(memory);if(n.equals("contains"))return memory.containsKey(a[0]);if(n.equals("edit"))return editor();
   if(n.startsWith("get"))return memory.containsKey(a[0])?memory.get(a[0]):a[1];return null;
  });cached.set(null,proxy);
 }
 public void onCreate(Bundle b){super.onCreate(b);start();}
 Object call(String name,String method,Class<?>[] types,Object...args)throws Exception{
  Object instance=singleton(name);return instance.getClass().getMethod(method,types).invoke(instance,args);
 }
 Object callback(Runnable body)throws Exception {
  Class<?> fn=type("kotlin.jvm.functions.Function0");
  return Proxy.newProxyInstance(getTargetContext().getClassLoader(),new Class[]{fn},(p,m,a)->{
   if(m.getName().equals("invoke")){body.run();return type("kotlin.Unit").getField("INSTANCE").get(null);}return null;
  });
 }
 public void onStart(){Bundle result=new Bundle();try{
  getUiAutomation();SystemClock.sleep(500);
  activity=startActivitySync(new Intent(Intent.ACTION_MAIN).setClassName(getTargetContext(),"com.swordfish.lemuroid.app.tv.main.MainTVActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  installProxy();
  String folder="external_folder", pref="com.swordfish.lemuroid.lib.preferences.RomFolderPreferences";
  memory.put("rom_folder_canonical_v1",true);memory.remove(folder);
  check(Boolean.FALSE.equals(call(pref,"isAccessible",new Class[]{Context.class},activity)),"Missing folder is inaccessible");
  final int[] ready={0},blocked={0};
  final Object[] holder={null};
  main(()->{try{holder[0]=type("com.swordfish.lemuroid.app.shared.hub.RomFolderGate").getConstructor(Context.class).newInstance(activity);}catch(Exception e){throw new RuntimeException(e);}});
  Object gate=holder[0];
  Class<?> fn=type("kotlin.jvm.functions.Function0");
  Method enter=gate.getClass().getMethod("enter",fn,fn,boolean.class);
  Object yes=callback(()->ready[0]++),no=callback(()->blocked[0]++);
  main(()->{try{enter.invoke(gate,yes,no,false);}catch(Exception e){throw new RuntimeException(e);}});
  long until=SystemClock.uptimeMillis()+12000;
  while(SystemClock.uptimeMillis()<until&&!text(getUiAutomation().getRootInActiveWindow()).contains("Configure a pasta dos jogos"))SystemClock.sleep(100);
  check(text(getUiAutomation().getRootInActiveWindow()).contains("Configure a pasta dos jogos"),"Native entry warning is visible");
  check(ready[0]==0&&blocked[0]==1,"Missing folder blocks module entry");
  main(()->{try{enter.invoke(gate,yes,no,false);}catch(Exception e){throw new RuntimeException(e);}});
  SystemClock.sleep(200);check(blocked[0]==1,"Repeated controller entry does not duplicate dialog");
  click("Voltar à Central");check(ready[0]==0,"Cancel never enters module");
  for(String module:new String[]{"JOGAR","LOCADORA","MULTIPLAYER"}){
   click(module);
   until=SystemClock.uptimeMillis()+7000;
   while(SystemClock.uptimeMillis()<until&&!text(getUiAutomation().getRootInActiveWindow()).contains("Configure a pasta dos jogos"))SystemClock.sleep(100);
   check(text(getUiAutomation().getRootInActiveWindow()).contains("Configure a pasta dos jogos"),"Actual dashboard blocks "+module+" without global folder");
   click("Voltar à Central");
  }
  main(()->{try{enter.invoke(gate,yes,no,false);}catch(Exception e){throw new RuntimeException(e);}});
  until=SystemClock.uptimeMillis()+5000;while(!text(getUiAutomation().getRootInActiveWindow()).contains("Configure a pasta dos jogos")&&SystemClock.uptimeMillis()<until)SystemClock.sleep(100);
  long keyTime=SystemClock.uptimeMillis();
  sendKeySync(new KeyEvent(keyTime,keyTime,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BUTTON_B,0));
  sendKeySync(new KeyEvent(keyTime,keyTime+30,KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BUTTON_B,0));
  SystemClock.sleep(400);
  check(!text(getUiAutomation().getRootInActiveWindow()).contains("Configure a pasta dos jogos")&&ready[0]==0,"Controller B dismisses warning without entering module");
  memory.put(folder,"content://invalid.lemuroid.provider/tree/missing");
  check(Boolean.FALSE.equals(call(pref,"isAccessible",new Class[]{Context.class},activity)),"Revoked or missing provider is inaccessible");
  check(memory.containsKey(folder),"Unavailable tree remains saved for reconnection");
  check(memory.get(folder).equals(call("com.swordfish.lemuroid.app.shared.hub.HubConfigManager","getGlobalRomFolderUri",new Class[]{Context.class},activity)),"Hub reads canonical folder");
  List<android.content.UriPermission> grants=new ArrayList<>(activity.getContentResolver().getPersistedUriPermissions());
  Set<String> beforeGrants=grantModes(grants);
  boolean testedReadable=false;
  for(android.content.UriPermission permission:grants){
   if(!permission.isReadPermission())continue;
   memory.put(folder,permission.getUri().toString());
   if(!Boolean.TRUE.equals(call(pref,"isAccessible",new Class[]{Context.class},activity)))continue;
   call(pref,"retainPermission",new Class[]{Context.class,android.net.Uri.class,int.class},activity,permission.getUri(),Intent.FLAG_GRANT_READ_URI_PERMISSION);
   check(Boolean.TRUE.equals(call(pref,"isAccessible",new Class[]{Context.class},activity)),"Selecting the same tree retains readable access");
   main(()->{try{enter.invoke(gate,yes,no,false);}catch(Exception e){throw new RuntimeException(e);}});
   until=SystemClock.uptimeMillis()+5000;while(ready[0]==0&&SystemClock.uptimeMillis()<until)SystemClock.sleep(100);
   check(ready[0]==1,"Accessible persisted folder permits entry");testedReadable=true;break;
  }
  result.putBoolean("realReadableGrantTested",testedReadable);
  check(beforeGrants.equals(grantModes(activity.getContentResolver().getPersistedUriPermissions())),"Existing persisted grants and read/write modes preserved");
  String html=new String(read(activity.getAssets().open("locadoura/index.html")),"UTF-8");
  check(!html.contains("brand-16bit.png")&&html.contains("launcher-portal.png"),"Packaged Locadora uses current portal logo");
  int id=activity.getResources().getIdentifier("brand_portal","drawable",activity.getPackageName());
  check(sameArtwork(read(activity.getResources().openRawResource(id)),read(activity.getAssets().open("locadoura/assets/img/launcher-portal.png"))),"Native and web loading use identical approved portal artwork");
  memory.remove(folder);
  main(()->{try{enter.invoke(gate,yes,no,false);}catch(Exception e){throw new RuntimeException(e);}});
  until=SystemClock.uptimeMillis()+5000;while(!text(getUiAutomation().getRootInActiveWindow()).contains("Configure a pasta dos jogos")&&SystemClock.uptimeMillis()<until)SystemClock.sleep(100);
  click("Configurar pasta");
  until=SystemClock.uptimeMillis()+12000;boolean picker=false;
  while(SystemClock.uptimeMillis()<until){AccessibilityNodeInfo window=getUiAutomation().getRootInActiveWindow();if(window!=null&&String.valueOf(window.getPackageName()).contains("documentsui")){picker=true;break;}SystemClock.sleep(100);}
  check(picker,"Configure action opens Android folder selector directly");
  sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);SystemClock.sleep(700);
  check(!memory.containsKey(folder),"Cancelling folder selection does not save a new root");
  result.putString("checks",new JSONArray(checks).toString());result.putString("result","PASS; in-memory canonical preferences; no ROM operations");finish(0,result);
 }catch(Throwable e){result.putString("window",text(getUiAutomation().getRootInActiveWindow()));result.putString("error",android.util.Log.getStackTraceString(e));result.putString("checks",checks.toString());finish(1,result);}finally{try{if(cached!=null)cached.set(null,original);}catch(Exception ignored){}if(activity!=null)main(()->activity.finish());}}
 Set<String> grantModes(List<android.content.UriPermission> grants){Set<String> result=new HashSet<>();for(android.content.UriPermission p:grants)result.add(p.getUri()+":"+p.isReadPermission()+":"+p.isWritePermission());return result;}
 boolean sameArtwork(byte[] a,byte[] b){android.graphics.Bitmap x=android.graphics.BitmapFactory.decodeByteArray(a,0,a.length),y=android.graphics.BitmapFactory.decodeByteArray(b,0,b.length);try{if(x==null||y==null||x.getWidth()!=y.getWidth()||x.getHeight()!=y.getHeight())return false;int[] xp=new int[x.getWidth()*x.getHeight()],yp=new int[xp.length];x.getPixels(xp,0,x.getWidth(),0,0,x.getWidth(),x.getHeight());y.getPixels(yp,0,y.getWidth(),0,0,y.getWidth(),y.getHeight());return Arrays.equals(xp,yp);}finally{if(x!=null)x.recycle();if(y!=null)y.recycle();}}
 byte[] read(InputStream in)throws Exception{try(InputStream source=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=source.read(b))!=-1)out.write(b,0,n);return out.toByteArray();}}
}
