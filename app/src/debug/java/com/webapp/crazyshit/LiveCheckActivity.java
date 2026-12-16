package com.webapp.crazyshit;

import android.app.*;
import android.os.*;
import android.util.Log;
import androidx.media3.common.Player;
import java.util.List;

// Temporary QA-branch observer. No replacement views or player.
public class LiveCheckActivity extends Activity implements Application.ActivityLifecycleCallbacks {
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Activity resumed;
    private int stage;
    private long start;
    private void report(String msg) { Log.i("ShowsCheck",msg); }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getApplication().registerActivityLifecycleCallbacks(this);
        new Thread(()->{
            try {
                var rows=new BrowseRepository().fetchCategories(this);
                boolean wrong=rows.stream().anyMatch(it->it.url.contains("cs-productions")||it.title.equalsIgnoreCase("CS PRODUCTIONS"));
                report("categories="+rows.size()+" productions="+wrong);
                if(wrong||rows.size()<10)throw new IllegalStateException();
                var cats=new BaddieHubRepository().fetchCategories(this);
                report("BaddieHub categories="+cats.size());
                runOnUiThread(()->{
                    startActivity(NativeFeedBrowserActivity.createShowDetails(this,cats.get(0),NativeFeedBrowserActivity.SOURCE_BADDIEHUB));
                    start=SystemClock.elapsedRealtime();
                    handler.postDelayed(this::poll,700);
                });
            }catch(Throwable t){report("FAIL "+t.getClass().getSimpleName());}
        }).start();
    }
    private void poll(){
        try{
            long elapsed=SystemClock.elapsedRealtime()-start;
            if(elapsed>50000){report("FAIL timeout stage="+stage);return;}
            if((stage==0||stage==2)&&resumed instanceof NativeFeedBrowserActivity){
                var field=NativeFeedBrowserActivity.class.getDeclaredField("showEpisodes");
                field.setAccessible(true);
                var list=(List<NativeContentItem>)field.get(resumed);
                if(list.size()>=2){
                    report("details episodes="+list.size()+" opening index="+(stage/2));
                    var open=NativeFeedBrowserActivity.class.getDeclaredMethod("openVideo",NativeContentItem.class);
                    open.setAccessible(true);
                    open.invoke(resumed,list.get(stage/2)); stage++; start=SystemClock.elapsedRealtime();
                }
            }else if((stage==1||stage==3)&&resumed instanceof ShowsWatchActivity){
                var field=VideoDetailActivity.class.getDeclaredField("player");
                field.setAccessible(true);
                Player p=(Player)field.get(resumed);
                if(p!=null){
                    if(p.getPlayerError()!=null){report("FAIL player="+p.getPlayerError().errorCode);return;}
                    report("state="+p.getPlaybackState()+" position="+p.getCurrentPosition()+" width="+p.getVideoSize().width+" playing="+p.isPlaying());
                    if(p.isPlaying()&&p.getCurrentPosition()>1800&&p.getVideoSize().width>0){
                        stage++; start=SystemClock.elapsedRealtime(); resumed.onBackPressed();
                    }
                }else if(elapsed>10000) report("pending resolution");
            }else if(stage==4 && resumed instanceof NativeFeedBrowserActivity){
                report("PASS two live videos advanced and returned to details");return;
            }
            handler.postDelayed(this::poll,800);
        }catch(Throwable t){report("FAIL "+t.getClass().getSimpleName());}
    }
    public void onActivityResumed(Activity a){resumed=a;}
    public void onActivityCreated(Activity a,Bundle b){}
    public void onActivityStarted(Activity a){}
    public void onActivityPaused(Activity a){if(resumed==a)resumed=null;}
    public void onActivityStopped(Activity a){}
    public void onActivitySaveInstanceState(Activity a, Bundle b){}
    public void onActivityDestroyed(Activity a){}
}
