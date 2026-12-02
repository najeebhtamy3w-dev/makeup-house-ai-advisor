package com.smartstock.ui;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Size;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.core.*;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import com.google.android.material.button.MaterialButton;
import com.google.common.util.concurrent.ListenableFuture;
import com.smartstock.R;
import java.io.File;
import java.util.concurrent.TimeUnit;

/** Dedicated rear-camera still capture. Uses only capabilities advertised by the bound camera. */
public class ProductCameraActivity extends BaseActivity {
    public static final String EXTRA_FILE="product_photo_file";
    PreviewView preview;
    ImageCapture capture;
    Camera camera;
    ProcessCameraProvider provider;
    File output;
    boolean taking, starting;
    MaterialButton flash, shutter, cancel;
    SeekBar zoom, exposure;

    @Override protected void onCreate(Bundle b){
        super.onCreate(b);setResult(RESULT_CANCELED);
        FrameLayout root=new FrameLayout(this);
        preview=new PreviewView(this);
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        root.addView(preview);
        LinearLayout controls=Ui.vbox(this,12);
        controls.setBackgroundColor(0xCC111111);
        zoom=new SeekBar(this);zoom.setMax(100);zoom.setEnabled(false);
        controls.addView(Ui.text(this,"التكبير • المس المنتج للتركيز",13,R.color.card,false));controls.addView(zoom);
        exposure=new SeekBar(this);exposure.setEnabled(false);
        controls.addView(Ui.text(this,"الإضاءة",13,R.color.card,false));controls.addView(exposure);
        LinearLayout bar=Ui.hbox(this);
        // Physical order must stay CAPTURE — FLASH — CANCEL even under Arabic RTL.
        bar.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LTR);
        shutter=Ui.button(this,"التقاط",Ui.Style.PRIMARY,R.drawable.ic_camera,v->take());shutter.setEnabled(false);
        flash=Ui.button(this,"فلاش: مغلق",Ui.Style.GOLD,R.drawable.ic_flash,v->toggleFlash());flash.setEnabled(false);
        shutter.setMinHeight(Ui.dp(this,72));
        bar.addView(shutter,Ui.weight(1));bar.addView(flash,Ui.weight(1));
        cancel=Ui.button(this,"إلغاء",Ui.Style.OUTLINE,R.drawable.ic_close,v->finish());
        bar.addView(cancel,Ui.weight(1));
        controls.addView(bar);
        root.addView(controls,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.BOTTOM));
        setContentView(root);applyInsets(root);
        androidx.activity.result.ActivityResultLauncher<String> permission=registerForActivityResult(new ActivityResultContracts.RequestPermission(),yes->{if(yes)start();else finish();});
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)start();else permission.launch(Manifest.permission.CAMERA);
    }

    @Override protected void onStart(){super.onStart();if(preview!=null&&ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)start();}

    @SuppressLint("ClickableViewAccessibility")
    void start(){
        if(starting||camera!=null||isFinishing()||isDestroyed())return;
        starting=true;
        ListenableFuture<ProcessCameraProvider> future=ProcessCameraProvider.getInstance(this);
        future.addListener(()->{
            starting=false;
            if(isFinishing()||isDestroyed()||!getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))return;
            try{
                provider=future.get();
                Preview p=new Preview.Builder().build();p.setSurfaceProvider(preview.getSurfaceProvider());
                ResolutionSelector resolution=new ResolutionSelector.Builder().setResolutionStrategy(
                    new ResolutionStrategy(new Size(1600,1200),ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build();
                capture=new ImageCapture.Builder().setResolutionSelector(resolution)
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).setJpegQuality(90).build();
                camera=provider.bindToLifecycle(this,CameraSelector.DEFAULT_BACK_CAMERA,p,capture);
                flash.setEnabled(camera.getCameraInfo().hasFlashUnit());
                ZoomState z=camera.getCameraInfo().getZoomState().getValue();
                zoom.setEnabled(z!=null&&z.getMaxZoomRatio()>z.getMinZoomRatio());
                zoom.setOnSeekBarChangeListener(listener(value->{if(camera!=null)camera.getCameraControl().setLinearZoom(value/100f);}));
                ExposureState e=camera.getCameraInfo().getExposureState();
                if(e.isExposureCompensationSupported()){
                    int min=e.getExposureCompensationRange().getLower(),max=e.getExposureCompensationRange().getUpper();
                    exposure.setMax(max-min);exposure.setProgress(e.getExposureCompensationIndex()-min);exposure.setEnabled(max>min);
                    exposure.setOnSeekBarChangeListener(listener(value->{if(camera!=null)camera.getCameraControl().setExposureCompensationIndex(min+value);}));
                }
                preview.setOnTouchListener((v,event)->{if(event.getAction()==MotionEvent.ACTION_UP)focus(event.getX(),event.getY());return true;});
                preview.post(()->focus(preview.getWidth()/2f,preview.getHeight()/2f));
                shutter.setEnabled(true);
            }catch(Exception e){Ui.error(this,new Exception("تعذر تشغيل كاميرا المنتج: "+e.getMessage(),e));}
        },ContextCompat.getMainExecutor(this));
    }
    interface Progress { void set(int value); }
    static SeekBar.OnSeekBarChangeListener listener(Progress callback){return new SeekBar.OnSeekBarChangeListener(){
        public void onProgressChanged(SeekBar s,int value,boolean user){if(user)callback.set(value);}
        public void onStartTrackingTouch(SeekBar s){}
        public void onStopTrackingTouch(SeekBar s){}
    };}
    void focus(float x,float y){
        if(camera==null||preview.getWidth()==0)return;
        MeteringPoint point=preview.getMeteringPointFactory().createPoint(x,y);
        FocusMeteringAction action=new FocusMeteringAction.Builder(point,FocusMeteringAction.FLAG_AF|FocusMeteringAction.FLAG_AE).setAutoCancelDuration(3,TimeUnit.SECONDS).build();
        if(camera.getCameraInfo().isFocusMeteringSupported(action))camera.getCameraControl().startFocusAndMetering(action);
    }
    void toggleFlash(){if(camera==null||capture==null||!camera.getCameraInfo().hasFlashUnit())return;
        int next=capture.getFlashMode()==ImageCapture.FLASH_MODE_OFF?ImageCapture.FLASH_MODE_AUTO:ImageCapture.FLASH_MODE_OFF;
        capture.setFlashMode(next);flash.setText(next==ImageCapture.FLASH_MODE_AUTO?"فلاش: تلقائي":"فلاش: مغلق");
    }
    void take(){if(capture==null||camera==null||taking)return;taking=true;shutter.setEnabled(false);
        try{
            if(getCacheDir().getUsableSpace()<40L*1024*1024)throw new java.io.IOException("مساحة التخزين غير كافية للتصوير");
            final File pending=File.createTempFile("product_capture_",".jpg",getCacheDir());output=pending;
            if(preview.getDisplay()!=null)capture.setTargetRotation(preview.getDisplay().getRotation());
            capture.takePicture(new ImageCapture.OutputFileOptions.Builder(pending).build(),ContextCompat.getMainExecutor(this),new ImageCapture.OnImageSavedCallback(){
                public void onImageSaved(ImageCapture.OutputFileResults r){
                    if(isFinishing()||isDestroyed()){pending.delete();return;}
                    setResult(RESULT_OK,new Intent().putExtra(EXTRA_FILE,pending.getName()));output=null;finish();
                }
                public void onError(ImageCaptureException e){taking=false;pending.delete();output=null;if(!isFinishing()&&!isDestroyed()){shutter.setEnabled(camera!=null);Ui.error(ProductCameraActivity.this,e);}}
            });
        }catch(Exception e){taking=false;shutter.setEnabled(camera!=null);Ui.error(this,e);}
    }
    @Override protected void onStop(){
        if(provider!=null)provider.unbindAll();camera=null;capture=null;
        if(shutter!=null)shutter.setEnabled(false);
        super.onStop();
    }
    @Override protected void onDestroy(){if(output!=null)output.delete();super.onDestroy();}
}
