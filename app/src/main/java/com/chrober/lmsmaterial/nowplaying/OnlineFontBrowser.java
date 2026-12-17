package com.chrober.lmsmaterial.nowplaying;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** On-demand native catalogue browser; the list never downloads preview fonts. */
final class OnlineFontBrowser {
    static final String BROWSE_LABEL = "Browse online fonts…";
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    interface Listener {
        void selected(String key);
        void removed(String key);
    }

    private final Activity activity;
    private final FontCatalogueCache cache;
    private final DownloadedFontStore store;
    private final Listener listener;
    private AlertDialog dialog;
    private TextView status;
    private EditText search;
    private Spinner category;
    private ListView list;
    private ArrayAdapter<String> adapter;
    private final List<Entry> visible = new ArrayList<>();
    private JSONArray catalogue = new JSONArray();
    private List<DownloadedFontStore.Font> installed = new ArrayList<>();
    private boolean busy;

    private static final class Entry {
        final String id,name,category;
        final boolean installed;
        Entry(String id,String name,String category,boolean installed) {
            this.id=id;this.name=name;this.category=category;this.installed=installed;
        }
    }

    OnlineFontBrowser(Activity activity, DownloadedFontStore store, Listener listener) {
        this.activity=activity;
        this.cache=new FontCatalogueCache(activity.getFilesDir());
        this.store=store;this.listener=listener;
    }
    private int dp(int n) {return Math.round(n*activity.getResources().getDisplayMetrics().density);}

    void show() {
        LinearLayout content=new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20),dp(8),dp(20),0);
        search=new EditText(activity);
        search.setSingleLine(true);search.setHint("Search fonts…");
        search.setContentDescription("Search fonts");
        content.addView(search,new LinearLayout.LayoutParams(-1,-2));
        category=new Spinner(activity);
        category.setContentDescription("Font category");
        ArrayAdapter<String> categories=new ArrayAdapter<>(activity,
                android.R.layout.simple_spinner_item,new String[]{"All categories","Installed",
                "Sans serif","Serif","Display","Handwriting","Monospace"});
        categories.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        category.setAdapter(categories);
        content.addView(category,new LinearLayout.LayoutParams(-1,-2));
        status=new TextView(activity);
        status.setText("Loading font catalogue…");
        content.addView(status,new LinearLayout.LayoutParams(-1,-2));
        list=new ListView(activity);
        adapter=new ArrayAdapter<>(activity,android.R.layout.simple_list_item_1,new ArrayList<String>());
        list.setAdapter(adapter);
        int height=Math.max(dp(120),Math.min(dp(360),activity.getResources().getDisplayMetrics().heightPixels/2));
        content.addView(list,new LinearLayout.LayoutParams(-1,height));
        dialog=new AlertDialog.Builder(activity).setTitle("Browse online fonts")
                .setView(content).setNegativeButton("Close",null)
                .setNeutralButton("Refresh",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> refresh(true));
        search.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){filter();}
            @Override public void afterTextChanged(Editable s){}
        });
        category.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(AdapterView<?> p,View v,int pos,long id){filter();}
            @Override public void onNothingSelected(AdapterView<?> p){}
        });
        list.setOnItemClickListener((p,v,pos,id) -> {
            if(busy||pos<0||pos>=visible.size())return;
            Entry e=visible.get(pos);
            if(e.installed) manage(e); else download(e);
        });
        // Do not open the soft keyboard on TV by default.
        list.requestFocus();
        refresh(false);
    }

    private boolean active() {
        return dialog!=null&&dialog.isShowing()&&!activity.isFinishing()&&!activity.isDestroyed();
    }
    private void post(Runnable action) {
        activity.runOnUiThread(() -> {if(active())action.run();});
    }
    private void setBusy(boolean value) {
        busy=value;
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(!value);
        // Keep close available during catalogue refresh, but not during installs.
    }

    private void refresh(boolean force) {
        if(busy)return;
        setBusy(true);
        status.setText("Checking font catalogue…");
        WORKER.execute(() -> {
            FontCatalogueCache.Snapshot old=cache.load();
            List<DownloadedFontStore.Font> saved=store.installed();
            post(() -> {
                installed=saved;
                if(old!=null)catalogue=old.fonts;
                filter();
                status.setText(old==null?"Loading font catalogue…":"Showing cached catalogue · checking for updates…");
            });
            try {
                FontCatalogueCache.Snapshot current=cache.refresh(FontsourceClient.HTTPS,force,System.currentTimeMillis());
                post(() -> {catalogue=current.fonts;filter();setBusy(false);
                    status.setText("Font catalogue · "+catalogue.length()+" families");});
            }catch(Exception e){
                post(() -> {setBusy(false);
                    status.setText(old==null?"Catalogue unavailable. Try Refresh.":"Refresh failed · showing cached catalogue");});
            }
        });
    }

    private void filter() {
        if(adapter==null)return;
        String query=search.getText().toString().trim().toLowerCase(Locale.ROOT);
        String selected=String.valueOf(category.getSelectedItem());
        java.util.Map<String,DownloadedFontStore.Font> local=new java.util.HashMap<>();
        for(DownloadedFontStore.Font f:installed)local.put(f.id,f);
        List<Entry> entries=new ArrayList<>();
        for(int i=0;i<catalogue.length();i++){
            JSONObject row=catalogue.optJSONObject(i);
            if(row==null)continue;
            String id=row.optString("id"),name=row.optString("family");
            if(builtIn(id,name))continue;
            boolean saved=local.remove(id)!=null;
            entries.add(new Entry(id,name,row.optString("category"),saved));
        }
        // An installed font remains manageable if the catalogue is offline
        // or a family disappears from the current provider listing.
        for(DownloadedFontStore.Font f:local.values())
            entries.add(new Entry(f.id,f.family,"",true));
        Collections.sort(entries,(a,b)->{
            int cmp=a.name.compareToIgnoreCase(b.name);
            return cmp==0?a.id.compareTo(b.id):cmp;
        });
        visible.clear();
        List<String> labels=new ArrayList<>();
        for(Entry e:entries){
            String cat=e.category.replace('-',' ');
            if(!e.name.toLowerCase(Locale.ROOT).contains(query))continue;
            if("Installed".equals(selected)&&!e.installed)continue;
            if(!"All categories".equals(selected)&&!"Installed".equals(selected)
                    &&!selected.equalsIgnoreCase(cat))continue;
            visible.add(e);
            labels.add(e.name+(e.installed?"  ·  Installed":cat.isEmpty()?"":"  ·  "+cat));
        }
        adapter.setNotifyOnChange(false);
        adapter.clear();adapter.addAll(labels);adapter.notifyDataSetChanged();
    }
    private static boolean builtIn(String id,String name) {
        if(DisplayFonts.index(id)!=0)return true;
        for(int i=1;i<DisplayFonts.LABELS.length;i++)
            if(DisplayFonts.LABELS[i].equalsIgnoreCase(name))return true;
        return false;
    }

    private void download(Entry entry) {
        new AlertDialog.Builder(activity).setTitle(entry.name)
                .setMessage("Download this font for offline use? It will become the selected display font.")
                .setNegativeButton("Cancel",null).setPositiveButton("Download",(d,w)->{
            setBusy(true);
            status.setText("Downloading "+entry.name+"…");
            dialog.setCancelable(false);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
            WORKER.execute(() -> {
                try{
                    DownloadedFontStore.Font font=store.install(entry.id,FontsourceClient.HTTPS);
                    post(() -> {listener.selected(font.key());dialog.dismiss();});
                }catch(Exception e){
                    post(() -> {
                        setBusy(false);dialog.setCancelable(true);
                        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
                        status.setText("Download failed. "+(e.getMessage()==null?"Try again.":e.getMessage()));
                    });
                }
            });
        }).show();
    }
    private void manage(Entry entry) {
        new AlertDialog.Builder(activity).setTitle(entry.name)
                .setItems(new String[]{"Use font","Remove downloaded font"},(d,which)->{
                    if(which==0){listener.selected(DownloadedFontStore.KEY_PREFIX+entry.id);dialog.dismiss();}
                    else new AlertDialog.Builder(activity).setTitle("Remove "+entry.name+"?")
                            .setNegativeButton("Cancel",null).setPositiveButton("Remove",(confirm,w)->{
                        setBusy(true);
                        WORKER.execute(() -> {
                            boolean removed=store.remove(entry.id);
                            List<DownloadedFontStore.Font> remaining=store.installed();
                            post(() -> {
                                installed=remaining;setBusy(false);
                                if(removed)listener.removed(DownloadedFontStore.KEY_PREFIX+entry.id);
                                filter();status.setText(removed?"Font removed":"Could not remove font");
                            });
                        });
                    }).show();
                }).setNegativeButton("Cancel",null).show();
    }
}
