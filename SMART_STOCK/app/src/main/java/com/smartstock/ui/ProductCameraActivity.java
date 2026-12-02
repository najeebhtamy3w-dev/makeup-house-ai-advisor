package com.smartstock.ui;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import com.google.common.util.concurrent.ListenableFuture;
import com.smartstock.R;
import java.io.File;

/** Dedicated rear-camera still capture. Scanner remains unchanged. No gallery intents. */
public class ProductCameraActivity extends BaseActivity {
    public static final String EXTRA_FILE="product_photo_file";
    PreviewView preview;ImageCapture capture;File output;boolean taking;
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);setResult(RESULT_CANCELED);
        FrameLayout root=new FrameLayout(this);preview=new PreviewView(this);preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);root.addView(preview);
        LinearLayout bar=Ui.hbox(this);bar.addView(Ui.button(this,"التقاط صورة المنتج",Ui.Style.PRIMARY,R.drawable.ic_camera,v->take()),Ui.weight(1));bar.addView(Ui.button(this,"إلغاء",Ui.Style.OUTLINE,R.drawable.ic_close,v->finish()),Ui.weight(1));
        root.addView(bar,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.BOTTOM));setContentView(root);applyInsets(root);
        androidx.activity.result.ActivityResultLauncher<String> permission=registerForActivityResult(new ActivityResultContracts.RequestPermission(),yes->{if(yes)start();else finish();});
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)start();else permission.launch(Manifest.permission.CAMERA);
    }
    void start(){ListenableFuture<ProcessCameraProvider> future=ProcessCameraProvider.getInstance(this);future.addListener(()->{try{
        ProcessCameraProvider provider=future.get();Preview p=new Preview.Builder().build();p.setSurfaceProvider(preview.getSurfaceProvider());
        capture=new ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).setJpegQuality(90).build();provider.bindToLifecycle(this,CameraSelector.DEFAULT_BACK_CAMERA,p,capture);
    }catch(Exception e){Ui.error(this,e);}},ContextCompat.getMainExecutor(this));}
    void take(){if(capture==null||taking)return;taking=true;try{
        output=File.createTempFile("product_capture_",".jpg",getCacheDir());
        capture.setTargetRotation(preview.getDisplay().getRotation());
        capture.takePicture(new ImageCapture.OutputFileOptions.Builder(output).build(),ContextCompat.getMainExecutor(this),new ImageCapture.OnImageSavedCallback(){
            public void onImageSaved(ImageCapture.OutputFileResults r){setResult(RESULT_OK,new Intent().putExtra(EXTRA_FILE,output.getName()));output=null;finish();}
            public void onError(ImageCaptureException e){taking=false;if(output!=null)output.delete();Ui.error(ProductCameraActivity.this,e);}
        });
    }catch(Exception e){taking=false;Ui.error(this,e);}}
    @Override protected void onDestroy(){if(output!=null)output.delete();super.onDestroy();}
}
