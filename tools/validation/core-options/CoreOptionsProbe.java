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
public final class CoreOptionsProbe extends Instrumentation {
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
 public void onStart(){Bundle result=new Bundle();try{
  getUiAutomation();SystemClock.sleep(500);
  activity=startActivitySync(new Intent(Intent.ACTION_MAIN).setClassName(getTargetContext(),"com.swordfish.lemuroid.app.tv.main.MainTVActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  installProxy();
  String base="com.swordfish.lemuroid.";
  Object companion=type(base+"lib.library.GameSystem").getField("Companion").get(null);
  Object system=companion.getClass().getMethod("findById",String.class).invoke(companion,"psx");
  List<?> configs=(List<?>)system.getClass().getMethod("getSystemCoreConfigs").invoke(system);Object selected=null;
  for(Object c:configs)if(c.getClass().getMethod("getCoreID").invoke(c).toString().equals("DUCKSTATION"))selected=c;
  final Object config=selected;check(config!=null,"DuckStation config found");
  Class<?> cv=type(base+"lib.core.CoreVariable"),co=type(base+"app.shared.coreoptions.CoreOption");
  List<Object> options=new ArrayList<>();
  options.add(co.getConstructor(cv,String.class,List.class).newInstance(cv.getConstructor(String.class,String.class).newInstance("duckstation_GPU.Renderer","Software"),"GPU Renderer",Arrays.asList("OpenGL","Software")));
  options.add(co.getConstructor(cv,String.class,List.class).newInstance(cv.getConstructor(String.class,String.class).newInstance("duckstation_GPU.ResolutionScale","1"),"Resolution Scale",Arrays.asList("1","2","4")));
  final Object catalog=singleton(base+"app.shared.coreoptions.CoreOptionsCatalog");
  catalog.getClass().getMethod("remember",Context.class,String.class,String.class,List.class).invoke(catalog,activity,"psx","DUCKSTATION",options);
  Object profile=Enum.valueOf((Class)type(base+"lib.preferences.PerformanceProfile"),"BALANCED");
  main(()->{try{catalog.getClass().getMethod("show",Context.class,system.getClass(),config.getClass(),profile.getClass()).invoke(catalog,activity,system,config,profile);}catch(Exception e){throw new RuntimeException(e);}});
  long until=SystemClock.uptimeMillis()+10000;
  while(SystemClock.uptimeMillis()<until&&!text(getUiAutomation().getRootInActiveWindow()).contains("GPU Renderer: Software"))SystemClock.sleep(100);
  check(text(getUiAutomation().getRootInActiveWindow()).contains("GPU Renderer: Software"),"Native options list shows effective profile value");
  String key="cv_psx_extra_DUCKSTATION__duckstation_GPU.Renderer";memory.remove(key);
  click("GPU Renderer: Software");click("OpenGL");
  check("OpenGL".equals(memory.get(key)),"Manual renderer selection committed to isolated core key");
  check(text(getUiAutomation().getRootInActiveWindow()).contains("GPU Renderer: OpenGL"),"Saved renderer reflected in parent list");
  click("Restaurar padrões");
  check(text(getUiAutomation().getRootInActiveWindow()).contains("Remover os ajustes"),"Reset confirmation visible");
  click("Cancelar");check("OpenGL".equals(memory.get(key)),"Cancel preserves manual choice");
  click("Restaurar padrões");click("Restaurar padrões");
  check(!memory.containsKey(key),"Reset removes isolated renderer override");
  check(Boolean.TRUE.equals(memory.get("core_options_reset_psx_DUCKSTATION")),"Reset suppresses this core legacy overrides");
  check(text(getUiAutomation().getRootInActiveWindow()).contains("GPU Renderer: Software"),"Reset restores profile renderer in UI");
  // Exercise the TV preference hierarchy with the actual shared data-store adapter.
  main(()->{try{
   Class<?> managerClass=type("androidx.preference.PreferenceManager");
   Object manager=managerClass.getConstructor(Context.class).newInstance(activity);
   Object shared=singleton(base+"lib.preferences.SharedPreferencesHelper");
   Object store=shared.getClass().getMethod("getSharedPreferencesDataStore",Context.class).invoke(shared,activity);
   managerClass.getMethod("setPreferenceDataStore",type("androidx.preference.PreferenceDataStore")).invoke(manager,store);
   Object screen=managerClass.getMethod("createPreferenceScreen",Context.class).invoke(manager,activity);
   Class<?> exposed=type(base+"lib.library.ExposedSetting"), wrapped=type(base+"app.shared.coreoptions.LemuroidCoreOption");
   Object setting=exposed.getConstructor(String.class,int.class,ArrayList.class).newInstance("duckstation_GPU.Renderer",0,new ArrayList<>());
   Object item=wrapped.getConstructor(exposed,co,String.class,String.class,String.class).newInstance(setting,options.get(0),"DUCKSTATION","extra_DUCKSTATION__duckstation_GPU.Renderer","Software");
   Object helper=singleton(base+"app.shared.coreoptions.CoreOptionsPreferenceHelper");
   Object advancedSetting=exposed.getConstructor(String.class,int.class,ArrayList.class).newInstance("duckstation_GPU.ResolutionScale",0,new ArrayList<>());
   Object advancedItem=wrapped.getConstructor(exposed,co,String.class,String.class,String.class).newInstance(advancedSetting,options.get(1),"DUCKSTATION","extra_DUCKSTATION__duckstation_GPU.ResolutionScale","1");
   int before=memory.size();
   helper.getClass().getMethod("addPreferences",type("androidx.preference.PreferenceScreen"),String.class,List.class,List.class).invoke(helper,screen,"psx",Arrays.asList(item),Arrays.asList(advancedItem));
   Object pref=screen.getClass().getMethod("findPreference",CharSequence.class).invoke(screen,key);
   check("Software".equals(pref.getClass().getMethod("getValue").invoke(pref)),"TV hierarchy retains current value when attached to PreferenceDataStore");
   check(before==memory.size(),"Opening TV preferences creates no manual override");
   check(Boolean.TRUE.equals(pref.getClass().getMethod("callChangeListener",Object.class).invoke(pref,"OpenGL")),"TV preference accepts explicit manual change");
   check("OpenGL".equals(memory.get(key)),"TV preference commits manual value through shared persistence");
  }catch(Exception e){throw new RuntimeException(e);}});
  result.putString("checks",new JSONArray(checks).toString());result.putString("result","PASS; in-memory preferences; no ROM operations");finish(0,result);
 }catch(Throwable e){result.putString("window",text(getUiAutomation().getRootInActiveWindow()));result.putString("error",android.util.Log.getStackTraceString(e));result.putString("checks",checks.toString());finish(1,result);}finally{try{if(cached!=null)cached.set(null,original);}catch(Exception ignored){}if(activity!=null)main(()->activity.finish());}}
}
