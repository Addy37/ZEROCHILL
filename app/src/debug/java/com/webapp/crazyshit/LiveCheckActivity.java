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
public class LiveCheckActivity extends Activity {
    final Handler ui=new Handler(Looper.getMainLooper());
    final String[] shelves={"categoryShelf","baddieHubCategoryShelf","efuktShelf","kaoticCategoryShelf","xMegaDriveCategoryShelf","crazyShelf"};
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
        new File(getFilesDir(),"review").mkdirs();
        active=this;
        hub=new ShowsHubView(this,item->{},item->{},item->{});
        setContentView(hub);
        hub.setActive(true);
        var io=java.util.concurrent.Executors.newFixedThreadPool(3);
        io.submit(()->load("categories",()->new BrowseRepository().fetchCategories(this),hub::setCategories));
        io.submit(()->load("baddie",()->new BaddieHubRepository().fetchCategories(this),hub::setBaddieHubCategories));
        io.submit(()->load("crazy",()->new BrowseRepository().fetchSeries(this),hub::setCrazyShit));
        io.submit(()->load("efukt",()->new EfuktRepository().fetchSeries(this),hub::setEfukt));
        io.submit(()->load("kaotic",()->new WebVideoSourceRepository().fetchCategories(this,WebVideoSourceRepository.Source.KAOTIC),hub::setKaoticCategories));
        io.submit(()->load("xmega",()->new XMegaDriveRepository().fetchCategories(this),hub::setXMegaDriveCategories));
        io.shutdown();
        after(12500,()->{hub.finishLoading();after(1500,()->shot("top",this::startShelf));});
    }
    void load(String source,java.util.concurrent.Callable<List<NativeContentItem>> fetch,java.util.function.Consumer<List<NativeContentItem>> show){
        try{
            var items=fetch.call();
            log(source+" received "+items.size());
            if(items.stream().anyMatch(x->x.url.contains("cs-productions")))log("FAIL cs-productions");
            ui.post(()->show.accept(items));
        }catch(Exception e){log(source+" "+e.getClass().getSimpleName());}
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
        if(row==shelves.length){log((loaded>0?"DONE":"FAIL")+" loaded="+loaded+" noItems="+missing);return;}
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
        if(pos>=rail.getAdapter().getItemCount()){row++;after(50,this::startShelf);return;}
        label=String.format(java.util.Locale.ROOT,"%d-%03d",row,pos);
        ((androidx.recyclerview.widget.GridLayoutManager)rail.getLayoutManager()).scrollToPositionWithOffset(pos,0);
        after(1200,()->shot("rail-"+label,()->{
            loaded++;
            if(pos==0){row++;after(50,this::startShelf);}
            else {pos+=4;after(50,this::navigate);}
        }));
    }
}
