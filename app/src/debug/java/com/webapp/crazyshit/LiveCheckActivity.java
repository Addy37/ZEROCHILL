package com.webapp.crazyshit;
import android.app.*;
import android.os.*;
import android.util.Log;
import android.view.*;
import android.widget.ScrollView;
import androidx.recyclerview.widget.RecyclerView;
import android.graphics.Bitmap;
import java.io.*;
import java.util.List;

// Observation only. The production main activity, adapters and provider requests are unchanged.
public class LiveCheckActivity extends Activity implements Application.ActivityLifecycleCallbacks {
    final Handler ui=new Handler(Looper.getMainLooper());
    final String[] shelves={"categoryShelf","baddieHubCategoryShelf","efuktShelf","kaoticCategoryShelf","xMegaDriveCategoryShelf","crazyShelf","thisWeekShelf"};
    Activity active;
    NativeMainActivity main;
    ShowsHubView hub;
    RecyclerView rail;
    int row, pos, tries, loaded, missing;
    String label;
    interface Step { void run() throws Exception; }
    void after(int delay,Step action){
        ui.postDelayed(()->{try{action.run();}catch(Throwable e){log("FAIL "+e.getClass().getSimpleName()+" "+e.getStackTrace()[0].getLineNumber());}},delay);
    }
    void log(String s){Log.i("ShowsCheck",s);}
    static Object read(Object target,String field)throws Exception {
        var f=target.getClass().getDeclaredField(field); f.setAccessible(true);return f.get(target);
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getApplication().registerActivityLifecycleCallbacks(this);
        new File(getFilesDir(),"review").mkdirs();
        startActivity(new android.content.Intent(this,NativeMainActivity.class));
        after(8000,this::begin);
    }
    // Use the real Shows tab restoration path on the disposable AVD, so a
    // different tab's video decoder never needs to start during inspection.
    @Override public void onActivityPreCreated(Activity activity,Bundle bundle){
        if(activity instanceof NativeMainActivity) try{
            var f=NativeMainActivity.class.getDeclaredField("restoredPrimaryPage");
            f.setAccessible(true); f.setInt(activity,MainPagerAdapter.PAGE_SERIES);
        }catch(Exception failure){log("FAIL restoration");}
    }
    void begin()throws Exception{
        main=(NativeMainActivity)active;
        after(2500,()->{
            Object[] pages=(Object[])read(read(main,"primaryPagerAdapter"),"pages");
            hub=(ShowsHubView)read(pages[MainPagerAdapter.PAGE_SERIES],"showsHub");
            shot("top",this::startShelf);
        });
    }
    void shot(String file,Step next){
        var window=active.getWindow();
        Bitmap b=Bitmap.createBitmap(360,800,Bitmap.Config.ARGB_8888);
        PixelCopy.request(window,b,status->{
            if(status==PixelCopy.SUCCESS){
                try(var stream=new FileOutputStream(new File(getFilesDir(),"review/"+file+".jpg"))){
                    b.compress(Bitmap.CompressFormat.JPEG,82,stream);
                }catch(Exception e){log("save failed");}
            }else log("capture failed "+status);
            b.recycle();
            after(40,next);
        },ui);
    }
    void startShelf()throws Exception{
        if(row==shelves.length){log("DONE loaded="+loaded+" noItems="+missing);return;}
        Object shelf=read(hub,shelves[row]);
        rail=(RecyclerView)read(shelf,"rail");
        View block=(View)read(shelf,"container");
        int count=rail.getAdapter().getItemCount();
        log("shelf "+shelves[row]+" count="+count);
        if(count==0){row++;after(200,this::startShelf);return;}
        ScrollView scroll=(ScrollView)read(hub,"scroll");
        int[] a=new int[2],b=new int[2];
        block.getLocationOnScreen(a);scroll.getLocationOnScreen(b);
        scroll.scrollBy(0,a[1]-b[1]-100);
        pos=0;
        after(1600,this::navigate);
    }
    void navigate()throws Exception{
        if(pos>=rail.getAdapter().getItemCount()||row==6&&pos>0){row++;after(200,this::startShelf);return;}
        label=String.format(java.util.Locale.ROOT,"%d-%03d",row,pos);
        if(pos%2==0)((androidx.recyclerview.widget.GridLayoutManager)rail.getLayoutManager()).scrollToPositionWithOffset(pos,0);
        after(pos%2==0?850:200,()->{
            if(pos%2==0)shot("rail-"+label,this::enter);else enter();
        });
    }
    void enter()throws Exception{
        if(row==6){pos++;navigate();return;}
        var holder=rail.findViewHolderForAdapterPosition(pos);
        if(holder==null){log("no holder "+label);pos++;navigate();return;}
        String title=String.valueOf(holder.itemView.getContentDescription());
        if(title.equalsIgnoreCase("Open CS Productions"))throw new IllegalArgumentException();
        tries=0;
        holder.itemView.performClick();
        after(2100,this::detail);
    }
    void detail()throws Exception{
        if(!(active instanceof NativeFeedBrowserActivity)){
            if(++tries<6){after(1000,this::detail);return;}
            log("no detail "+label);
            pos++;after(600,this::navigate);return;
        }
        int count=((List<?>)read(active,"showEpisodes")).size();
        if(count==0 && ++tries<5){after(1200,this::detail);return;}
        if(count==0)missing++;else loaded++;
        log("detail "+label+" items="+count);
        shot("page-"+label,()->{
            active.onBackPressed();tries=0;after(570,this::back);
        });
    }
    void back()throws Exception{
        if(active!=main){
            if(tries++<10){after(600,this::back);return;}
            log("FAIL Back "+label);return;
        }
        pos++;navigate();
    }
    public void onActivityResumed(Activity a){active=a;}
    public void onActivityCreated(Activity a,Bundle b){}
    public void onActivityStarted(Activity a){}
    public void onActivityPaused(Activity a){if(active==a)active=null;}
    public void onActivityStopped(Activity a){}
    public void onActivitySaveInstanceState(Activity a,Bundle b){}
    public void onActivityDestroyed(Activity a){}
}
