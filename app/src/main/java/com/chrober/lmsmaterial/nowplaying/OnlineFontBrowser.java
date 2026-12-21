package com.chrober.lmsmaterial.nowplaying;

import android.app.AlertDialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.KeyEvent;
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

/** Native browser with bounded, visible-row previews and offline font management. */
final class OnlineFontBrowser {
    static final String BROWSE_LABEL = "Manage online fonts…";
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    static final String DEFAULT_PREVIEW_TEXT="When the Music's Over \u2022 Strange Days (1967)";
    static final String PREVIEW_TEXT_KEY="font_preview_text";
    private static final int MAX_PREVIEW_LOADS=3;
    private static final ExecutorService PREVIEWS = Executors.newFixedThreadPool(MAX_PREVIEW_LOADS);
    private final android.os.Handler previewHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final java.util.LinkedHashMap<String,android.graphics.Typeface> previewFaces=
            new java.util.LinkedHashMap<String,android.graphics.Typeface>(32,0.75f,true){
                @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,android.graphics.Typeface> e){
                    return size()>24;
                }
            };
    private final java.util.Set<String> previewFailed=new java.util.HashSet<>();
    private final java.util.Set<String> incompatible=new java.util.HashSet<>();
    private final java.util.Map<String,Long> sizes=new java.util.HashMap<>();
    private final java.util.Set<String> marked=new java.util.HashSet<>();
    private final FontPreviewCache previewCache;
    private final Runnable previewTask=this::loadVisiblePreview;
    private android.widget.CheckBox showPreviews, allowOnline;
    private final FontsourceConsent consent;
    private final SessionOptions options;
    private FontsourceClient.Session session;
    private boolean changingPermission, localBusy;
    private android.widget.Button browseTab,installedTab,selectAll,removeSelected;
    private LinearLayout installedControls;
    private boolean installedMode;
    private final java.util.Set<String> previewInFlight=new java.util.HashSet<>();
    private android.widget.Button closeButton,refreshButton;
    private View browseIndicator,installedIndicator;
    private volatile boolean closed;
    private boolean scrolling;
    private int navigationKey=KeyEvent.KEYCODE_UNKNOWN;
    private int consumedNavigationKey=KeyEvent.KEYCODE_UNKNOWN;
    private android.widget.Button jumpTo;
    private LinearLayout browseControls;
    private String returnFontId;
    private int returnFontTop;
    private boolean sideBySide;
    private Boolean appliedSideBySide;
    /** UI-only preferences shared by dialogs in one Activity session. */
    static final class SessionOptions {
        boolean showPreviews;
        String previewText=DEFAULT_PREVIEW_TEXT;
        String category="all";

        void setCategory(String key){
            category=FontListNavigation.categoryKey(FontListNavigation.categoryIndex(key));
        }
    }

    interface Listener {
        void removed(List<String> keys);
        void closed();
    }

    private final MainActivity activity;
    private final FontCatalogueCache cache;
    private final DownloadedFontStore store;
    private final Listener listener;
    private AlertDialog dialog;
    private TextView status,countStatus;
    private AlertDialog consentDialog,privacyDialog;
    private EditText search,previewText;
    private android.widget.Button clearSearch;
    private View previewTextFrame;
    private Spinner category;
    private ListView list;
    private ArrayAdapter<String> adapter;
    private final List<Entry> visible = new ArrayList<>();
    private JSONArray catalogue = new JSONArray();
    private List<DownloadedFontStore.Font> installed = new ArrayList<>();
    private boolean busy;

    private static final class Entry {
        final String id,name,category;
        boolean installed;
        Entry(String id,String name,String category,boolean installed) {
            this.id=id;this.name=name;this.category=category;this.installed=installed;
        }
    }

    OnlineFontBrowser(MainActivity activity, DownloadedFontStore store, SessionOptions options, Listener listener) {
        this.activity=activity;
        this.options=options;
        String savedText=activity.getSharedPreferences("material_now_playing",0)
                .getString(PREVIEW_TEXT_KEY,DEFAULT_PREVIEW_TEXT);
        this.options.previewText=savedText==null||savedText.isEmpty()?DEFAULT_PREVIEW_TEXT:savedText;
        this.cache=new FontCatalogueCache(activity.getFilesDir());
        this.store=store;this.listener=listener;
        this.previewCache=new FontPreviewCache(activity.getCacheDir());
        this.consent=new FontsourceConsent(activity);
        if(consent.enabled())session=consent.session();
    }
    private int dp(int n) {return Math.round(n*activity.getResources().getDisplayMetrics().density);}
    private LinearLayout.LayoutParams spacedRow(int topDp){
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(topDp);
        return params;
    }

    void show() {
        android.widget.FrameLayout root=new android.widget.FrameLayout(activity);
        root.setBackgroundColor(activity.settingsBackgroundColor());
        LinearLayout content=new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(28),dp(12),dp(28),dp(12));
        root.addView(content,new android.widget.FrameLayout.LayoutParams(-1,-1,android.view.Gravity.TOP|android.view.Gravity.CENTER_HORIZONTAL));
        TextView heading=activity.label("Manage online fonts",28,activity.settingsTextColor(),true);
        content.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        // Controls can scroll independently on short TV displays. The weighted
        // list below is measured in the remaining visible window, never behind
        // the dialog's footer or outside its viewport.
        android.widget.ScrollView headerScroll=new android.widget.ScrollView(activity){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                if(sideBySide){super.onMeasure(widthSpec,heightSpec);return;}
                int limit=Math.max(dp(96),Math.round(getResources().getDisplayMetrics().heightPixels*0.40f));
                int mode=View.MeasureSpec.getMode(heightSpec);
                int size=View.MeasureSpec.getSize(heightSpec);
                int bounded=mode==View.MeasureSpec.UNSPECIFIED?limit:Math.min(size,limit);
                super.onMeasure(widthSpec,View.MeasureSpec.makeMeasureSpec(bounded,View.MeasureSpec.AT_MOST));
            }
        };
        LinearLayout header=new LinearLayout(activity);
        header.setOrientation(LinearLayout.VERTICAL);
        headerScroll.addView(header,new android.widget.ScrollView.LayoutParams(-1,-2));
        content.addView(headerScroll,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout privacyControls=new LinearLayout(activity);
        allowOnline=new android.widget.CheckBox(activity);
        allowOnline.setText("Allow online font access");
        activity.styleSettingsCheckbox(allowOnline);
        allowOnline.setChecked(consent.enabled());
        privacyControls.addView(allowOnline,new LinearLayout.LayoutParams(0,-2,1));
        android.widget.Button privacy=activity.button("Privacy information");
        privacy.setOnClickListener(v -> showPrivacyInformation());
        LinearLayout.LayoutParams privacyParams=new LinearLayout.LayoutParams(-2,-2);
        privacyParams.leftMargin=dp(8);
        privacyControls.addView(privacy,privacyParams);
        header.addView(privacyControls,new LinearLayout.LayoutParams(-1,-2));
        showPreviews=new android.widget.CheckBox(activity);
        showPreviews.setText("Show previews");activity.styleSettingsCheckbox(showPreviews);
        showPreviews.setChecked(options.showPreviews);
        header.addView(showPreviews,spacedRow(4));
        previewText=createTextEditor(DEFAULT_PREVIEW_TEXT, "Preview Text");
        previewText.setId(View.generateViewId());
        previewText.setText(options.previewText);
        TextView previewLabel=activity.label("Preview Text",14,activity.settingsSecondaryColor(),false);
        previewLabel.setTag("font-preview:label");
        previewLabel.setLabelFor(previewText.getId());
        LinearLayout previewGroup=new LinearLayout(activity);
        previewGroup.setOrientation(LinearLayout.VERTICAL);
        previewGroup.addView(previewLabel,new LinearLayout.LayoutParams(-1,-2));
        previewGroup.addView(activity.framedControl(previewText),spacedRow(4));
        previewTextFrame=previewGroup;
        previewTextFrame.setVisibility(options.showPreviews?View.VISIBLE:View.GONE);
        header.addView(previewTextFrame,spacedRow(4));
        previewText.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence value,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence value,int start,int before,int count){
                String entered=value.toString();
                options.previewText=entered.isEmpty()?DEFAULT_PREVIEW_TEXT:entered;
                android.content.SharedPreferences.Editor prefs=activity.getSharedPreferences("material_now_playing",0).edit();
                if(entered.isEmpty())prefs.remove(PREVIEW_TEXT_KEY);else prefs.putString(PREVIEW_TEXT_KEY,entered);
                prefs.apply();
                // Rebind only visible rows: preserve keyboard focus, list selection and scroll.
                if(list==null||adapter==null)return;
                for(int i=0;i<list.getChildCount();i++){
                    int position=list.getFirstVisiblePosition()+i;
                    if(position>=0&&position<visible.size())adapter.getView(position,list.getChildAt(i),list);
                }
            }
            @Override public void afterTextChanged(Editable value){}
        });
        LinearLayout tabs=new LinearLayout(activity);
        browseTab=tab("Browse");
        installedTab=tab("Installed (0)");
        browseIndicator=new View(activity);installedIndicator=new View(activity);
        tabs.addView(tabItem(browseTab,browseIndicator),new LinearLayout.LayoutParams(0,-2,1));
        tabs.addView(tabItem(installedTab,installedIndicator),new LinearLayout.LayoutParams(0,-2,1));
        updateTabs();
        header.addView(tabs,spacedRow(8));
        search=createTextEditor("Search fonts…","Search fonts");
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setId(View.generateViewId());
        clearSearch=activity.button("\u00d7");
        clearSearch.setId(View.generateViewId());
        clearSearch.setTextSize(24);
        clearSearch.setPadding(0,0,0,0);
        clearSearch.setContentDescription("Clear search");
        if(android.os.Build.VERSION.SDK_INT>=26)clearSearch.setTooltipText("Clear search");
        clearSearch.setVisibility(View.INVISIBLE);
        search.setNextFocusRightId(clearSearch.getId());
        clearSearch.setNextFocusLeftId(search.getId());
        clearSearch.setOnClickListener(v -> {search.setText("");finishEditor(search);});
        LinearLayout searchRow=new LinearLayout(activity);
        searchRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        searchRow.addView(activity.framedControl(search),new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams clearParams=new LinearLayout.LayoutParams(dp(48),dp(48));
        clearParams.setMarginStart(dp(8));
        searchRow.addView(clearSearch,clearParams);
        header.addView(searchRow,spacedRow(8));
        browseControls=new LinearLayout(activity);
        browseControls.setGravity(android.view.Gravity.CENTER_VERTICAL);
        category=new Spinner(activity);
        category.setContentDescription("Font category");
        ArrayAdapter<String> categories=activity.themedSpinnerAdapter(java.util.Arrays.asList(FontListNavigation.CATEGORY_LABELS));
        categories.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        category.setAdapter(categories);
        category.setSelection(FontListNavigation.categoryIndex(options.category));
        browseControls.addView(activity.framedControl(category),new LinearLayout.LayoutParams(0,-2,1));
        jumpTo=activity.button("Jump to…");
        jumpTo.setContentDescription("Jump to font initial");
        jumpTo.setEnabled(false);
        LinearLayout.LayoutParams jumpParams=new LinearLayout.LayoutParams(-2,-2);
        jumpParams.leftMargin=dp(8);
        browseControls.addView(jumpTo,jumpParams);
        header.addView(browseControls,spacedRow(8));
        installedControls=new LinearLayout(activity);
        selectAll=activity.button("Select all");
        removeSelected=activity.button("Remove selected");
        installedControls.addView(selectAll,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams removeParams=new LinearLayout.LayoutParams(0,-2,1);
        removeParams.leftMargin=dp(8);
        installedControls.addView(removeSelected,removeParams);
        installedControls.setVisibility(View.GONE);
        header.addView(installedControls,spacedRow(8));
        countStatus=activity.label("",14,activity.settingsSecondaryColor(),false);
        countStatus.setVisibility(View.GONE);
        header.addView(countStatus,spacedRow(8));
        status=activity.label("Loading font catalogue…",14,activity.settingsSecondaryColor(),false);
        header.addView(status,spacedRow(4));
        list=new ListView(activity){
            @Override protected void onFocusChanged(boolean focused,int direction,android.graphics.Rect previous){
                super.onFocusChanged(focused,direction,previous);
                if(focused)restoreListSelection();
            }
        };
        list.setId(View.generateViewId());
        adapter=newBrowseAdapter();
        list.setAdapter(adapter);
        content.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout actions=new LinearLayout(activity);
        refreshButton=activity.button("Refresh");closeButton=activity.button("Close");
        actions.addView(refreshButton,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams closeParams=new LinearLayout.LayoutParams(0,-2,1);
        closeParams.leftMargin=dp(8);
        actions.addView(closeButton,closeParams);
        content.addView(actions,spacedRow(8));
        LinearLayout listPanel=new LinearLayout(activity);
        listPanel.setOrientation(LinearLayout.VERTICAL);
        Runnable reflow=() -> reflowLayout(root,content,headerScroll,heading,listPanel,actions,privacy);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,oright,obottom)->reflow.run());
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((oldFocus,newFocus)->{
            // Avoid reparenting a focused editor while the IME is open.
            if((oldFocus==search||oldFocus==previewText)&&newFocus!=oldFocus)root.post(reflow);
        });
        dialog=new AlertDialog.Builder(activity).create();
        dialog.show();
        if(dialog.getWindow()!=null){
            // Replace AlertDialog's intrinsic custom panel: it can measure a
            // tall child and then clip it. A window-owned root receives the
            // real available height, so the weighted list is its true viewport.
            dialog.getWindow().setContentView(root);
            // AlertDialog inspected an empty view before show() and may have
            // marked its window as not accepting an IME. The real content
            // includes an EditText, so allow the soft keyboard explicitly.
            dialog.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(activity.settingsBackgroundColor()));
            dialog.getWindow().setLayout(-1,-1);
        }
        closeButton.setOnClickListener(v -> dialog.dismiss());
        refreshButton.setOnClickListener(v -> refresh(true));
        jumpTo.setOnClickListener(v -> chooseInitial());
        // Dialog key listener runs before the focused native ListView, but
        // never claims media or directional keys outside that list.
        dialog.setOnKeyListener((d,key,event)->list.hasFocus()&&handleListKey(key,event));
        list.setOnFocusChangeListener((v,focused)->{
            if(!focused){navigationKey=KeyEvent.KEYCODE_UNKNOWN;consumedNavigationKey=KeyEvent.KEYCODE_UNKNOWN;schedulePreviews();}
        });
        dialog.setOnDismissListener(d -> {
            closed=true;previewHandler.removeCallbacks(previewTask);
            if(session!=null)session.cancel();
            listener.closed();
        });
        allowOnline.setOnCheckedChangeListener((v,checked) -> {
            if(changingPermission)return;
            if(checked){
                reflectPermission(false);
                requestPermission();
            }else disableOnline();
        });
        browseTab.setOnClickListener(v -> switchTab(false));
        installedTab.setOnClickListener(v -> switchTab(true));
        showPreviews.setOnCheckedChangeListener((v,checked) -> {
            options.showPreviews=checked;
            if(!checked&&previewText.hasFocus())finishEditor(previewText);
            previewTextFrame.setVisibility(checked?View.VISIBLE:View.GONE);
            adapter.notifyDataSetChanged();schedulePreviews();
        });
        selectAll.setOnClickListener(v -> {
            boolean all=!visible.isEmpty();
            for(Entry e:visible)if(!marked.contains(e.id))all=false;
            for(Entry e:visible)if(all)marked.remove(e.id);else marked.add(e.id);
            updateChecks();
        });
        removeSelected.setOnClickListener(v -> removeMarked());
        list.setOnScrollListener(new android.widget.AbsListView.OnScrollListener(){
            @Override public void onScrollStateChanged(android.widget.AbsListView v,int state){
                scrolling=state!=SCROLL_STATE_IDLE;
                if(!scrolling)schedulePreviews();
                else previewHandler.removeCallbacks(previewTask);
            }
            @Override public void onScroll(android.widget.AbsListView v,int first,int count,int total){
                schedulePreviews();
            }
        });
        search.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){
                clearSearch.setVisibility(s.length()==0?View.INVISIBLE:View.VISIBLE);
                filter();
            }
            @Override public void afterTextChanged(Editable s){}
        });
        category.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(AdapterView<?> p,View v,int pos,long id){
                options.setCategory(FontListNavigation.categoryKey(pos));
                filter();
            }
            @Override public void onNothingSelected(AdapterView<?> p){}
        });
        list.setOnItemClickListener((p,v,pos,id) -> {
            if(busy||pos<0||pos>=visible.size())return;
            Entry e=visible.get(pos);
            if(installedMode) {
                if(list.isItemChecked(pos))marked.add(e.id);else marked.remove(e.id);
                updateChecks();
            }else if(e.installed) manage(e); else preflight(e);
        });
        // Do not open the soft keyboard on TV by default.
        list.requestFocus();
        if(consent.enabled())refresh(false);
        else {
            switchTab(true);
            loadInstalled();
            if(consent.needsNotice())requestPermission();
        }
    }

    private void reflectPermission(boolean enabled) {
        changingPermission=true;
        allowOnline.setChecked(enabled);
        changingPermission=false;
    }

    private String localPrivacyNotice() {
        try(java.io.InputStream input=activity.getAssets().open("privacy_notice.txt")){
            return new String(FontsourceClient.read(input,64*1024),java.nio.charset.StandardCharsets.UTF_8);
        }catch(java.io.IOException unavailable){return FontsourceConsent.NOTICE;}
    }

    private TextView settingsDialogTitle(String value,String tag){
        TextView title=activity.label(value,28,activity.settingsTextColor(),true);
        title.setTag(tag);title.setPadding(dp(28),dp(22),dp(28),dp(8));
        title.setBackgroundColor(activity.settingsBackgroundColor());
        return title;
    }

    private void showSettingsDialog(AlertDialog dialog){
        dialog.show();
        if(dialog.getWindow()!=null)dialog.getWindow().setBackgroundDrawable(
                new android.graphics.drawable.ColorDrawable(activity.settingsBackgroundColor()));
        TextView message=dialog.findViewById(android.R.id.message);
        if(message!=null){message.setTextColor(activity.settingsTextColor());message.setTextSize(16);}
        ListView choices=dialog.getListView();
        if(choices!=null)choices.setBackgroundColor(activity.settingsBackgroundColor());
        int spacing=dp(4);
        for(int which:new int[]{AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL,AlertDialog.BUTTON_POSITIVE}){
            android.widget.Button control=dialog.getButton(which);
            if(control==null)continue;
            android.widget.Button styled=activity.button(control.getText().toString());
            control.setAllCaps(false);control.setTextSize(16);
            control.setTextColor(styled.getTextColors());control.setBackground(styled.getBackground());
            if(control.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams){
                android.view.ViewGroup.MarginLayoutParams params=(android.view.ViewGroup.MarginLayoutParams)control.getLayoutParams();
                params.setMarginStart(params.getMarginStart()+spacing);
                params.setMarginEnd(params.getMarginEnd()+spacing);
                params.topMargin+=spacing;
                params.bottomMargin+=spacing;
                control.setLayoutParams(params);
            }
        }
    }

    private void showPrivacyInformation() {
        privacyDialog=new AlertDialog.Builder(activity)
                .setCustomTitle(settingsDialogTitle("Privacy information","font-privacy:title"))
                .setMessage(localPrivacyNotice()+"\n\nPublic privacy notice: "+FontsourceConsent.POLICY_URL)
                .setPositiveButton("Close",null)
                .setNeutralButton("Open full notice",(d,w)->{
                    // Only an explicit user action opens an external browser.
                    try {
                        activity.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(FontsourceConsent.POLICY_URL)));
                    }catch(android.content.ActivityNotFoundException unavailable){
                        AlertDialog fallback=new AlertDialog.Builder(activity)
                                .setCustomTitle(settingsDialogTitle("Privacy notice","font-privacy-fallback:title"))
                                .setMessage(FontsourceConsent.POLICY_URL).setPositiveButton("Close",null).create();
                        showSettingsDialog(fallback);
                    }
                }).create();
        showSettingsDialog(privacyDialog);
    }

    private static void detach(View view){
        if(view.getParent() instanceof android.view.ViewGroup)
            ((android.view.ViewGroup)view.getParent()).removeView(view);
    }

    private void reflowLayout(android.widget.FrameLayout root,LinearLayout content,
            android.widget.ScrollView headerScroll,TextView heading,LinearLayout listPanel,
            LinearLayout actions,android.widget.Button privacy){
        if(closed||root.getWidth()<=0||root.getHeight()<=0||(search!=null&&search.hasFocus())||(previewText!=null&&previewText.hasFocus()))return;
        float density=activity.getResources().getDisplayMetrics().density;
        int widthDp=Math.round(root.getWidth()/density),heightDp=Math.round(root.getHeight()/density);
        int uiMode=activity.getResources().getConfiguration().uiMode;
        boolean television=(uiMode & android.content.res.Configuration.UI_MODE_TYPE_MASK)
                ==android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
                ||activity.getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK);
        boolean side=FontListNavigation.sideBySide(widthDp,heightDp,television);
        int width=Math.min(root.getWidth(),dp(side?1100:720));
        android.widget.FrameLayout.LayoutParams contentParams=(android.widget.FrameLayout.LayoutParams)content.getLayoutParams();
        if(contentParams.width!=width){contentParams.width=width;content.setLayoutParams(contentParams);}
        if(appliedSideBySide!=null && appliedSideBySide==side)return;
        View focused=root.findFocus();
        boolean listFocused=list.hasFocus();
        int position=list.getSelectedItemPosition();
        View row=list.getSelectedView();
        int offset=row==null?0:row.getTop()-list.getPaddingTop();
        sideBySide=side;appliedSideBySide=side;
        detach(heading);detach(headerScroll);detach(list);detach(actions);detach(listPanel);
        content.removeAllViews();listPanel.removeAllViews();
        privacy.setText(side?"Privacy":"Privacy information");
        int right=side?list.getId():View.NO_ID;
        privacy.setNextFocusRightId(right);
        jumpTo.setNextFocusRightId(right);
        showPreviews.setNextFocusRightId(right);
        previewText.setNextFocusRightId(right);
        clearSearch.setNextFocusRightId(right);
        removeSelected.setNextFocusRightId(right);
        if(side){
            content.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-1,0.44f);
            left.rightMargin=dp(16);
            content.addView(headerScroll,left);
            listPanel.addView(heading,new LinearLayout.LayoutParams(-1,-2));
            listPanel.addView(list,new LinearLayout.LayoutParams(-1,0,1));
            listPanel.addView(actions,spacedRow(8));
            content.addView(listPanel,new LinearLayout.LayoutParams(0,-1,0.56f));
        }else{
            content.setOrientation(LinearLayout.VERTICAL);
            content.addView(heading,new LinearLayout.LayoutParams(-1,-2));
            content.addView(headerScroll,new LinearLayout.LayoutParams(-1,-2));
            content.addView(list,new LinearLayout.LayoutParams(-1,0,1));
            content.addView(actions,spacedRow(8));
        }
        if(focused!=null)focused.post(() -> {
            if(!active()||!focused.isAttachedToWindow())return;
            focused.requestFocus();
            if(listFocused&&position>=0&&position<visible.size()){
                int height=row==null?dp(72):row.getHeight();
                int bounded=Math.max(0,Math.min(offset,Math.max(0,list.getHeight()-height)));
                list.setSelectionFromTop(position,bounded);
            }
        });
    }

    private EditText createTextEditor(String hint,String description){
        EditText editor=new EditText(activity){
            @Override public boolean onKeyPreIme(int keyCode,KeyEvent event){
                if(keyCode==KeyEvent.KEYCODE_BACK&&hasFocus()){
                    if(event.getAction()==KeyEvent.ACTION_UP)finishEditor(this);
                    return event.getAction()==KeyEvent.ACTION_DOWN||event.getAction()==KeyEvent.ACTION_UP;
                }
                return super.onKeyPreIme(keyCode,event);
            }
        };
        editor.setSingleLine(true);editor.setHint(hint);editor.setContentDescription(description);
        editor.setTextColor(activity.settingsTextColor());editor.setHintTextColor(activity.settingsSecondaryColor());
        editor.setTextSize(18);editor.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        editor.setOnEditorActionListener((view,action,event)->{
            boolean enter=event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER;
            if(action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE||
                    action==android.view.inputmethod.EditorInfo.IME_ACTION_NEXT||
                    action==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH||
                    action==android.view.inputmethod.EditorInfo.IME_ACTION_GO||enter){
                if(event==null||event.getAction()==KeyEvent.ACTION_UP)finishEditor(editor);
                return true;
            }
            return false;
        });
        editor.setOnClickListener(v -> showEditorKeyboard(editor));
        editor.setOnKeyListener((v,key,event)->{
            if(key!=KeyEvent.KEYCODE_DPAD_CENTER)return false;
            if(event.getAction()==KeyEvent.ACTION_UP)showEditorKeyboard(editor);
            return event.getAction()==KeyEvent.ACTION_DOWN||event.getAction()==KeyEvent.ACTION_UP;
        });
        return editor;
    }

    private void finishEditor(EditText editor){
        android.view.inputmethod.InputMethodManager ime=(android.view.inputmethod.InputMethodManager)
                activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if(ime!=null)ime.hideSoftInputFromWindow(editor.getWindowToken(),0);
        if(!visible.isEmpty())list.requestFocus();
        else if(!installedMode&&category.isShown())category.requestFocus();
        else closeButton.requestFocus();
    }

    private void showEditorKeyboard(EditText editor){
        editor.requestFocus();
        editor.post(() -> {
            if(!active()||!editor.hasFocus())return;
            android.view.inputmethod.InputMethodManager ime=(android.view.inputmethod.InputMethodManager)
                    activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if(ime!=null)ime.showSoftInput(editor,0);
        });
    }

    private void requestPermission() {
        consent.markSeen();
        TextView title=settingsDialogTitle("Online fonts","font-consent:title");
        consentDialog=new AlertDialog.Builder(activity).setCustomTitle(title)
                .setMessage(FontsourceConsent.NOTICE)
                .setNegativeButton("Cancel",null)
                .setNeutralButton("Privacy information",(d,w)->showPrivacyInformation())
                .setPositiveButton("Enable online fonts",(d,w)->{
                    if(!active())return;
                    consent.setEnabled(true);
                    session=consent.session();
                    previewInFlight.clear();previewFailed.clear();incompatible.clear();
                    reflectPermission(true);
                    switchTab(false);
                    refresh(false);
                }).create();
        showSettingsDialog(consentDialog);
    }

    private void disableOnline() {
        // Persist revocation before cancelling any active/queued requests.
        consent.setEnabled(false);
        FontsourceClient.Session old=session;session=null;
        if(old!=null)old.cancel();
        previewHandler.removeCallbacks(previewTask);
        previewInFlight.clear();previewFaces.clear();previewFailed.clear();incompatible.clear();
        // Retain the user's preview preference. Online permission is
        // independently required before any preview request can start.
        dialog.setCancelable(true);
        closeButton.setEnabled(true);
        setBusy(false);
        switchTab(true);
        loadInstalled();
    }

    private void loadInstalled() {
        // Local-only operation, even when the user has not granted permission.
        WORKER.execute(() -> {
            List<DownloadedFontStore.Font> saved=store.installed();
            FontCatalogueCache.Snapshot offline=cache.load();
            java.util.Map<String,Long> usage=new java.util.HashMap<>();
            for(DownloadedFontStore.Font f:saved)usage.put(f.id,store.size(f.id));
            post(() -> {
                if(!online()&&offline!=null)catalogue=offline.fonts;
                installed=saved;sizes.clear();sizes.putAll(usage);
                filter();
                if(!consent.enabled()&&installedMode)
                    setNotice(installed.size()+" downloaded fonts · "+formatBytes(totalBytes())
                            +" · Online access disabled");
            });
        });
    }

    private void setNotice(String message){
        status.setText(message);
        status.setVisibility(message==null||message.isEmpty()?View.GONE:View.VISIBLE);
    }

    private long totalBytes(){
        long bytes=0;for(long n:sizes.values())bytes+=n;return bytes;
    }

    private boolean online(){return session!=null&&consent.enabled();}
    private void postOnline(FontsourceClient.Session request,Runnable action){
        post(() -> {if(session==request&&online())action.run();});
    }

    private boolean active() {
        return dialog!=null&&dialog.isShowing()&&!activity.isFinishing()&&!activity.isDestroyed();
    }
    private void post(Runnable action) {
        activity.runOnUiThread(() -> {if(active())action.run();});
    }
    private void setBusy(boolean value) {
        busy=value;
        refreshButton.setEnabled(!value&&!installedMode&&online());
        browseTab.setEnabled(!value&&installedMode);
        installedTab.setEnabled(!value&&!installedMode);
        allowOnline.setEnabled(!localBusy);
        jumpTo.setEnabled(!installedMode&&!value&&!visible.isEmpty());
        updateChecks();
        if(!value)schedulePreviews();
        // Keep close available during catalogue refresh, but not during installs.
    }

    private void refresh(boolean force) {
        if(busy||!online())return;
        final FontsourceClient.Session request=session;
        setBusy(true);
        setNotice("Checking font catalogue…");
        if(force){previewFailed.clear();incompatible.clear();previewFaces.clear();}
        WORKER.execute(() -> {
            FontCatalogueCache.Snapshot old=cache.load();
            List<DownloadedFontStore.Font> saved=store.installed();
            java.util.Map<String,Long> usage=new java.util.HashMap<>();
            for(DownloadedFontStore.Font f:saved)usage.put(f.id,store.size(f.id));
            postOnline(request,() -> {
                installed=saved;sizes.clear();sizes.putAll(usage);
                if(old!=null)catalogue=old.fonts;
                filter();
                setNotice(old==null?"Loading font catalogue…":"Showing cached catalogue · checking for updates…");
            });
            try {
                FontCatalogueCache.Snapshot current=cache.refresh(request,force,System.currentTimeMillis());
                postOnline(request,() -> {catalogue=current.fonts;filter();setBusy(false);
                    if(!installedMode)setNotice("");});
            }catch(Exception e){
                postOnline(request,() -> {setBusy(false);
                    if(!installedMode)setNotice(old==null?"Catalogue unavailable. Try Refresh.":"Refresh failed · showing cached catalogue");});
            }
        });
    }

    private void filter() {
        if(adapter==null)return;
        String query=search.getText().toString().trim().toLowerCase(Locale.ROOT);
        String selected=FontListNavigation.categoryKey(category.getSelectedItemPosition());
        java.util.Map<String,DownloadedFontStore.Font> local=new java.util.HashMap<>();
        for(DownloadedFontStore.Font f:installed)local.put(f.id,f);
        List<Entry> entries=new ArrayList<>();
        int bundled=0;
        for(int i=0;i<catalogue.length();i++){
            JSONObject row=catalogue.optJSONObject(i);
            if(row==null)continue;
            String id=row.optString("id"),name=row.optString("family");
            if(builtIn(id,name)){bundled++;continue;}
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
            if(!e.name.toLowerCase(Locale.ROOT).contains(query))continue;
            if(installedMode&&!e.installed)continue;
            if(!installedMode&&!"all".equals(selected)&&!selected.equalsIgnoreCase(e.category))continue;
            visible.add(e);
            if(installedMode) {
                String active=activity.getSharedPreferences("material_now_playing",0)
                        .getString("display_font","default");
                labels.add(e.name+"  ·  "+formatBytes(sizes.containsKey(e.id)?sizes.get(e.id):0)
                        +((DownloadedFontStore.KEY_PREFIX+e.id).equals(active)?"  ·  Active font":""));
            }else labels.add(browseLabel(e));
        }
        if(installedMode&&!marked.isEmpty()){
            java.util.Set<String> shownIds=new java.util.HashSet<>();
            for(Entry entry:visible)shownIds.add(entry.id);
            marked.retainAll(shownIds);
        }
        adapter.setNotifyOnChange(false);
        adapter.clear();adapter.addAll(labels);adapter.notifyDataSetChanged();
        installedTab.setText("Installed ("+installed.size()+")");
        jumpTo.setEnabled(!installedMode&&!busy&&!visible.isEmpty());
        if(installedMode) {
            countStatus.setVisibility(View.GONE);
            setNotice(installed.size()+" downloaded fonts · "+formatBytes(totalBytes())
                    +(online()?"":" · Online access disabled"));
            updateChecks();
        }else{
            countStatus.setText(visible.size()+" shown · "+catalogue.length()+" catalogue"
                    +(bundled>0?" · "+bundled+" built in":" families"));
            countStatus.setVisibility(View.VISIBLE);
            schedulePreviews();
        }
    }

    private static String browseLabel(Entry e){
        String cat=e.category.replace('-',' ');
        return e.name+(e.installed?"  ·  Installed":cat.isEmpty()?"":"  ·  "+cat);
    }

    // Only the status of an existing row changes on install/remove. Do not
    // replace the adapter, clear the list, or change selection/scroll position.
    private void updateBrowseRow(Entry entry,boolean installedNow) {
        entry.installed=installedNow;
        for(Entry e:visible)if(e.id.equals(entry.id))e.installed=installedNow;
        installedTab.setText("Installed ("+installed.size()+")");
        if(installedMode){filter();return;}
        for(int i=0;i<list.getChildCount();i++){
            int position=list.getFirstVisiblePosition()+i;
            if(position>=0&&position<visible.size()&&entry.id.equals(visible.get(position).id))
                adapter.getView(position,list.getChildAt(i),list);
        }
    }

    private static String formatBytes(long bytes) {
        return bytes>=1024*1024?String.format(Locale.ROOT,"%.1f MB",bytes/1048576.0)
                :String.format(Locale.ROOT,"%.0f KB",bytes/1024.0);
    }

    private ArrayAdapter<String> newBrowseAdapter() {
        return new ArrayAdapter<String>(activity,android.R.layout.simple_list_item_2,android.R.id.text1,
                new ArrayList<String>()){
            @Override public View getView(int pos,View recycled,android.view.ViewGroup parent){
                View row=super.getView(pos,recycled,parent);
                TextView sample=row.findViewById(android.R.id.text2);
                Entry entry=pos<visible.size()?visible.get(pos):null;
                TextView name=row.findViewById(android.R.id.text1);
                name.setTextColor(activity.settingsTextColor());
                sample.setTextColor(activity.settingsSecondaryColor());
                if(entry!=null)name.setText(browseLabel(entry));
                sample.setTypeface(android.graphics.Typeface.DEFAULT);
                sample.setVisibility(showPreviews.isChecked()?View.VISIBLE:View.GONE);
                if(entry!=null&&showPreviews.isChecked()){
                    android.graphics.Typeface face=previewFaces.get(entry.id);
                    if(face!=null){sample.setTypeface(face);sample.setText(options.previewText);sample.setTextSize(20);}
                    else {sample.setTextSize(14);sample.setText(incompatible.contains(entry.id)
                            ?"Unsupported package":previewFailed.contains(entry.id)
                            ?"Preview unavailable":"");}
                }
                return row;
            }
        };
    }

    private final class InstalledRow extends LinearLayout implements android.widget.Checkable {
        final android.widget.CheckedTextView name;
        final TextView sample;
        InstalledRow(){
            super(activity);setOrientation(VERTICAL);
            name=new android.widget.CheckedTextView(activity);
            android.content.res.TypedArray indicator=activity.obtainStyledAttributes(new int[]{android.R.attr.listChoiceIndicatorMultiple});
            try{name.setCheckMarkDrawable(indicator.getDrawable(0));}finally{indicator.recycle();}
            name.setTextColor(activity.settingsTextColor());name.setTextSize(16);name.setMinHeight(dp(48));
            name.setPadding(dp(16),dp(8),dp(16),dp(8));
            sample=new TextView(activity);sample.setId(android.R.id.text2);sample.setTextColor(activity.settingsSecondaryColor());
            sample.setPadding(dp(16),0,dp(16),dp(8));
            addView(name,new LinearLayout.LayoutParams(-1,-2));
            addView(sample,new LinearLayout.LayoutParams(-1,-2));
        }
        @Override public void setChecked(boolean value){name.setChecked(value);}
        @Override public boolean isChecked(){return name.isChecked();}
        @Override public void toggle(){name.toggle();}
    }
    private ArrayAdapter<String> newInstalledAdapter(){
        return new ArrayAdapter<String>(activity,android.R.layout.simple_list_item_1,new ArrayList<String>()){
            @Override public View getView(int pos,View recycled,android.view.ViewGroup parent){
                InstalledRow row=recycled instanceof InstalledRow?(InstalledRow)recycled:new InstalledRow();
                Entry entry=pos<visible.size()?visible.get(pos):null;
                row.name.setText(getItem(pos));row.setChecked(entry!=null&&marked.contains(entry.id));
                row.sample.setVisibility(showPreviews.isChecked()?View.VISIBLE:View.GONE);
                android.graphics.Typeface face=entry==null?null:previewFaces.get(entry.id);
                row.sample.setTypeface(face==null?android.graphics.Typeface.DEFAULT:face);
                row.sample.setTextSize(face==null?14:20);
                row.sample.setText(face==null?(entry!=null&&previewFailed.contains(entry.id)?"Preview unavailable":"")
                        :options.previewText);
                return row;
            }
        };
    }

    private android.widget.Button tab(String label){
        android.widget.Button button=new android.widget.Button(activity);
        button.setAllCaps(false);button.setText(label);button.setTextSize(16);
        button.setTextColor(activity.settingsTextColor());
        android.graphics.drawable.StateListDrawable background=new android.graphics.drawable.StateListDrawable();
        android.graphics.drawable.GradientDrawable focused=new android.graphics.drawable.GradientDrawable();
        focused.setColor((activity.settingsAccentColor() & 0x00ffffff) | 0x33000000);
        focused.setCornerRadius(dp(6));
        background.addState(new int[]{android.R.attr.state_focused},focused);
        background.addState(new int[]{},new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        button.setBackground(background);
        button.setMinHeight(dp(44));
        button.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);
                info.setClassName("android.app.ActionBar$Tab");
                info.setSelected(host.isSelected());
            }
        });
        return button;
    }
    private View tabItem(android.widget.Button tab,View indicator){
        LinearLayout item=new LinearLayout(activity);item.setOrientation(LinearLayout.VERTICAL);
        item.addView(tab,new LinearLayout.LayoutParams(-1,-2));
        item.addView(indicator,new LinearLayout.LayoutParams(-1,dp(3)));
        return item;
    }
    private void updateTabs(){
        if(browseTab==null||installedTab==null||browseIndicator==null||installedIndicator==null)return;
        browseTab.setSelected(!installedMode);installedTab.setSelected(installedMode);
        browseIndicator.setBackgroundColor(!installedMode?activity.settingsAccentColor():android.graphics.Color.TRANSPARENT);
        installedIndicator.setBackgroundColor(installedMode?activity.settingsAccentColor():android.graphics.Color.TRANSPARENT);
    }

    private void switchTab(boolean installedOnly) {
        if(busy||installedMode==installedOnly)return;
        installedMode=installedOnly;
        previewFailed.clear();incompatible.clear();
        updateTabs();
        returnFontId=null;
        marked.clear();previewHandler.removeCallbacks(previewTask);
        navigationKey=KeyEvent.KEYCODE_UNKNOWN;consumedNavigationKey=KeyEvent.KEYCODE_UNKNOWN;
        browseControls.setVisibility(installedMode?View.GONE:View.VISIBLE);
        installedControls.setVisibility(installedMode?View.VISIBLE:View.GONE);
        adapter=installedMode?newInstalledAdapter():newBrowseAdapter();
        list.setChoiceMode(installedMode?ListView.CHOICE_MODE_MULTIPLE:ListView.CHOICE_MODE_NONE);
        list.setAdapter(adapter);
        setBusy(false);filter();
        if(!installedMode)setNotice(online()?"":"Online access disabled · showing cached catalogue");
    }
    private void updateChecks() {
        if(!installedMode||list==null)return;
        boolean all=!visible.isEmpty();
        list.clearChoices();
        for(int i=0;i<visible.size();i++){
            boolean checked=marked.contains(visible.get(i).id);
            list.setItemChecked(i,checked);if(!checked)all=false;
        }
        selectAll.setText(all?"Deselect all":"Select all");
        selectAll.setEnabled(!busy&&!visible.isEmpty());
        removeSelected.setText("Remove selected ("+marked.size()+")");
        removeSelected.setEnabled(!busy&&!marked.isEmpty());
    }
    private void removeMarked() {
        if(busy||marked.isEmpty())return;
        List<String> ids=new ArrayList<>(marked);
        AlertDialog confirm=new AlertDialog.Builder(activity)
                .setCustomTitle(settingsDialogTitle("Remove "+ids.size()+" downloaded fonts?","font-remove:title"))
                .setMessage("If the active font is removed, Material Skin's default font will be used.")
                .setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->{
                    localBusy=true;setBusy(true);dialog.setCancelable(false);
                    closeButton.setEnabled(false);
                    WORKER.execute(() -> {
                        List<String> removed=new ArrayList<>();
                        for(String id:ids)if(store.remove(id))removed.add(id);
                        List<DownloadedFontStore.Font> remaining=store.installed();
                        post(() -> {
                            installed=remaining;
                            List<String> removedKeys=new ArrayList<>();
                            for(String id:removed){sizes.remove(id);marked.remove(id);
                                removedKeys.add(DownloadedFontStore.KEY_PREFIX+id);}
                            if(!removedKeys.isEmpty())listener.removed(removedKeys);
                            localBusy=false;setBusy(false);dialog.setCancelable(true);
                            closeButton.setEnabled(true);
                            filter();if(removed.size()!=ids.size())setNotice("Some fonts could not be removed");
                        });
                    });
                }).create();
            showSettingsDialog(confirm);
    }

    private List<String> visibleNames(){
        List<String> names=new ArrayList<>(visible.size());
        for(Entry entry:visible)names.add(entry.name);
        return names;
    }

    private void chooseInitial(){
        if(busy||installedMode||visible.isEmpty())return;
        List<String> letters=FontListNavigation.initials(visibleNames());
        String[] choices=letters.toArray(new String[0]);
        int selected=list.getSelectedItemPosition();
        if(selected<0)selected=list.getFirstVisiblePosition();
        int checked=selected>=0&&selected<visible.size()
                ?letters.indexOf(FontListNavigation.initial(visible.get(selected).name)):-1;
        ArrayAdapter<String> initials=new ArrayAdapter<String>(activity,android.R.layout.select_dialog_singlechoice,
                android.R.id.text1,choices){
            @Override public View getView(int position,View recycled,android.view.ViewGroup parent){
                View row=super.getView(position,recycled,parent);
                TextView label=row.findViewById(android.R.id.text1);
                label.setTextColor(activity.settingsTextColor());
                return row;
            }
        };
        AlertDialog jump=new AlertDialog.Builder(activity).setCustomTitle(settingsDialogTitle("Jump to","font-jump:title"))
                .setSingleChoiceItems(initials,checked,(d,which)->{
                    d.dismiss();
                    int target=FontListNavigation.firstForInitial(visibleNames(),choices[which]);
                    if(target>=0){
                        returnFontId=null; // An explicit alphabet jump supersedes the saved row.
                        list.requestFocus();
                        moveTo(target);
                    }
                }).setNegativeButton("Cancel",null).create();
            showSettingsDialog(jump);
    }

    private void moveTo(int target){
        if(target<0||target>=visible.size())return;
        // A selected row must remain actionable with D-pad center. No
        // smooth-scroll animations or adapter rebuilds for rapid jumps.
        list.setSelectionFromTop(target,list.getPaddingTop());
        schedulePreviews();
    }

    // Save the selected family and its pixel offset before leaving the list.
    // Native ListView focus traversal may otherwise choose a different row on return.
    private void rememberListSelection(){
        int position=list.getSelectedItemPosition();
        View row=list.getSelectedView();
        if(position<0||row==null){
            position=list.getFirstVisiblePosition();
            row=list.getChildAt(0);
        }
        returnFontId=position>=0&&position<visible.size()?visible.get(position).id:null;
        returnFontTop=row==null?0:row.getTop()-list.getPaddingTop();
    }

    private void restoreListSelection(){
        String id=returnFontId;
        returnFontId=null;
        if(id==null)return;
        // A category/search change can move or remove the saved family.
        for(int i=0;i<visible.size();i++){
            if(id.equals(visible.get(i).id)){
                list.setSelectionFromTop(i,returnFontTop);
                return;
            }
        }
    }

    private boolean focusListControl(boolean left){
        View preferred=installedMode?(left?selectAll:removeSelected):(left?jumpTo:category);
        View alternate=installedMode?(left?removeSelected:selectAll):(left?category:jumpTo);
        rememberListSelection();
        for(View target:new View[]{preferred,alternate,search}){
            if(target.isShown()&&target.isEnabled()&&target.isFocusable()&&target.requestFocus())
                return true;
        }
        returnFontId=null;
        return false;
    }

    private boolean handleListKey(int key,KeyEvent event){
        boolean horizontal=key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT;
        if(horizontal){
            if(event.getAction()==KeyEvent.ACTION_DOWN){
                if(event.getRepeatCount()!=0)return true;
                return focusListControl(key==KeyEvent.KEYCODE_DPAD_LEFT);
            }
            return event.getAction()==KeyEvent.ACTION_UP;
        }
        boolean vertical=key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN;
        boolean page=key==KeyEvent.KEYCODE_MEDIA_REWIND||key==KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                ||key==KeyEvent.KEYCODE_PAGE_UP||key==KeyEvent.KEYCODE_PAGE_DOWN;
        if(!vertical&&!page)return false;
        if(event.getAction()==KeyEvent.ACTION_UP){
            if(navigationKey==key)navigationKey=KeyEvent.KEYCODE_UNKNOWN;
            boolean consumed=consumedNavigationKey==key;
            if(consumed)consumedNavigationKey=KeyEvent.KEYCODE_UNKNOWN;
            schedulePreviews();
            return page||consumed;
        }
        if(event.getAction()!=KeyEvent.ACTION_DOWN)return false;
        navigationKey=key;
        previewHandler.removeCallbacks(previewTask);
        if(visible.isEmpty())return page;
        int direction=(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_MEDIA_REWIND
                ||key==KeyEvent.KEYCODE_PAGE_UP)?-1:1;
        int current=list.getSelectedItemPosition();
        if(current<0)current=list.getFirstVisiblePosition();
        // At the ends, leave native focus traversal to reach the controls.
        if(vertical && ((direction<0&&current<=0)||(direction>0&&current>=visible.size()-1))){
            consumedNavigationKey=KeyEvent.KEYCODE_UNKNOWN;
            return false;
        }
        int step=page?FontListNavigation.pageStep(list.getLastVisiblePosition()-list.getFirstVisiblePosition()+1)
                :FontListNavigation.repeatStep(event.getEventTime()-event.getDownTime());
        int target=FontListNavigation.target(current,direction*step,visible.size());
        View selected=list.getSelectedView();
        int rowHeight=selected==null?dp(72):selected.getHeight();
        int top=Math.max(list.getPaddingTop(),(list.getHeight()-rowHeight)/2);
        list.setSelectionFromTop(target,top);
        // The matching key-up must not also be dispatched to ListView: it
        // otherwise updates its selector separately from our selected row.
        consumedNavigationKey=key;
        return true;
    }

    private void schedulePreviews() {
        previewHandler.removeCallbacks(previewTask);
        if(!closed&&!busy&&!scrolling&&navigationKey==KeyEvent.KEYCODE_UNKNOWN
                &&showPreviews!=null&&showPreviews.isChecked())
            previewHandler.postDelayed(previewTask,200);
    }
    private void loadVisiblePreview() {
        if(!active()||busy||scrolling||navigationKey!=KeyEvent.KEYCODE_UNKNOWN||!showPreviews.isChecked())return;
        int first=Math.max(0,list.getFirstVisiblePosition()),last=Math.min(visible.size()-1,list.getLastVisiblePosition());
        for(int i=first;i<=last&&previewInFlight.size()<MAX_PREVIEW_LOADS;i++){
            Entry entry=visible.get(i);
            if(previewFaces.containsKey(entry.id)||previewFailed.contains(entry.id)||
                    incompatible.contains(entry.id)||previewInFlight.contains(entry.id))continue;
            previewInFlight.add(entry.id);
            loadPreview(entry,session,installedMode);
        }
    }
    private void loadPreview(Entry entry,FontsourceClient.Session request,boolean localOnly){
        PREVIEWS.execute(() -> {
            android.graphics.Typeface face=null;boolean unsupported=false;
            try {
                if(entry.installed){
                    byte[] woff=store.previewWoff(entry.id);
                    if(woff!=null)face=WoffPreview.load(woff,activity.getCacheDir());
                }
            }catch(Exception invalidLocal){ /* Try an existing preview cache next. */ }
            try {
                if(face==null)face=previewCache.getCached(entry.id,System.currentTimeMillis(),request!=null);
                if(face==null&&!localOnly&&request!=null&&!closed) {
                    DownloadedFontStore.Plan plan=DownloadedFontStore.prepare(entry.id,request);
                    if(!closed)face=previewCache.get(plan,request);
                }
            }catch(Exception e){
                unsupported=e.getMessage()!=null&&e.getMessage().contains("No compatible static");
            }
            final android.graphics.Typeface result=face;final boolean bad=unsupported;
            post(() -> {
                if(session!=request)return; // A revoked session must not publish or start network work.
                previewInFlight.remove(entry.id);
                if(result!=null)previewFaces.put(entry.id,result);
                else if(bad)incompatible.add(entry.id);else previewFailed.add(entry.id);
                for(int i=0;i<list.getChildCount();i++){
                    int position=list.getFirstVisiblePosition()+i;
                    if(position>=0&&position<visible.size()&&entry.id.equals(visible.get(position).id))
                        adapter.getView(position,list.getChildAt(i),list);
                }
                schedulePreviews();
            });
        });
    }
    private static boolean builtIn(String id,String name) {
        if(DisplayFonts.index(id)!=0)return true;
        for(int i=1;i<DisplayFonts.LABELS.length;i++)
            if(DisplayFonts.LABELS[i].equalsIgnoreCase(name))return true;
        return false;
    }

    private void preflight(Entry entry) {
        // A prior preview failure may be transient; always allow a fresh preflight.
        if(!online())return;
        final FontsourceClient.Session request=session;
        setBusy(true);setNotice("Checking "+entry.name+"…");
        WORKER.execute(() -> {
            try{
                DownloadedFontStore.Plan plan=DownloadedFontStore.prepare(entry.id,request);
                postOnline(request,() -> download(entry,plan));
            }catch(Exception e){
                postOnline(request,() -> {setBusy(false);
                    if(e.getMessage()!=null&&e.getMessage().contains("No compatible static")){
                        incompatible.add(entry.id);adapter.notifyDataSetChanged();
                    }
                    setNotice("Cannot prepare font: "+(e.getMessage()==null?"Try again.":e.getMessage()));});
            }
        });
    }
    private void download(Entry entry,DownloadedFontStore.Plan plan) {
        if(!online())return;
        final FontsourceClient.Session request=session;
        setBusy(true);
        setNotice("Downloading "+entry.name+"…");
        WORKER.execute(() -> {
            try{
                DownloadedFontStore.Font font=store.install(plan,request,(done,total)->
                        postOnline(request,() -> setNotice("Downloading "+entry.name+" · "+done+"/"+total+" files")));
                List<DownloadedFontStore.Font> saved=store.installed();
                long bytes=store.size(font.id);
                postOnline(request,() -> {
                    installed=saved;sizes.put(font.id,bytes);
                    updateBrowseRow(entry,true);
                    setBusy(false);
                    setNotice(font.family+" installed");
                });
            }catch(Exception e){
                postOnline(request,() -> {
                    setBusy(false);
                    setNotice("Download failed. "+(e.getMessage()==null?"Try again.":e.getMessage()));
                });
            }
        });
    }
    private void manage(Entry entry) {
        AlertDialog confirm=new AlertDialog.Builder(activity)
                .setCustomTitle(settingsDialogTitle("Remove "+entry.name+"?","font-remove:title"))
                .setMessage("Remove this downloaded font? If it is the active font, Material Skin's default will be used.")
                .setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->{
                    localBusy=true;setBusy(true);
                    dialog.setCancelable(false);
                    closeButton.setEnabled(false);
                    WORKER.execute(() -> {
                        boolean removed=store.remove(entry.id);
                        List<DownloadedFontStore.Font> remaining=store.installed();
                        post(() -> {
                            installed=remaining;localBusy=false;setBusy(false);
                            dialog.setCancelable(true);
                            closeButton.setEnabled(true);
                            if(removed){
                                sizes.remove(entry.id);
                                listener.removed(Collections.singletonList(DownloadedFontStore.KEY_PREFIX+entry.id));
                                updateBrowseRow(entry,false);
                            }
                            setNotice(removed?"Font removed":"Could not remove font");
                        });
                    });
                }).create();
            showSettingsDialog(confirm);
    }
}
