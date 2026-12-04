package com.makeuphouse.visualfinderlite

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.makeuphouse.visualfinderlite.excel.SessionStore
import com.makeuphouse.visualfinderlite.lens.GoogleImageChoice
import com.makeuphouse.visualfinderlite.lens.GoogleReturn
import com.makeuphouse.visualfinderlite.web.ImageDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Android share target for user-selected Google/Lens results. No automatic image approval. */
class GoogleResultActivity:ComponentActivity(){
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        if(intent.action!=Intent.ACTION_SEND){finish();return}
        lifecycleScope.launch{
            try{
                val targets=withContext(Dispatchers.IO){SessionStore(applicationContext).use{store->
                    GoogleReturn.tokens(this@GoogleResultActivity).mapNotNull{token->runCatching{val (id,row)=store.target(token);token to store.get(id,row)}.getOrNull()}
                }}
                if(targets.isEmpty()){AlertDialog.Builder(this@GoogleResultActivity).setMessage("ابدأ بحث Google من الصنف المطلوب داخل جلسة Excel أولًا، ثم شارك النتيجة إلى الباحث البصري.").setPositiveButton("إغلاق"){_,_->finish()}.setOnCancelListener{finish()}.show();return@launch}
                val labels=targets.map{(_,p)->"${p.name} • صف ${p.row}"}.toTypedArray()
                AlertDialog.Builder(this@GoogleResultActivity).setTitle("استخدام الصورة الجديدة للصنف")
                    .setItems(labels){_,index->receive(targets[index].first,targets[index].second)}
                    .setNegativeButton("إلغاء"){_,_->finish()}.setOnCancelListener{finish()}.show()
            }catch(e:Exception){failure(e)}
        }
    }
    private fun receive(token:String,p:SessionStore.Product){
        val stream=IntentCompat.getParcelableExtra(intent,Intent.EXTRA_STREAM,Uri::class.java)?:intent.clipData?.takeIf{it.itemCount==1}?.getItemAt(0)?.uri
        val text=intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
        val link=Regex("https://[^\\s]+").find(text)?.value
        if(stream==null){
            val url=link?.let{GoogleImageChoice.original(listOf(it))?:com.makeuphouse.visualfinderlite.lens.GoogleLens.resultPage(it)}
            if(url==null){failure(IllegalArgumentException("شارك صورة فعلية أو رابط HTTPS صالحًا"));return}
            // A generic product page is opened for contextual image selection, never accepted as image bytes.
            val original=link?.let{GoogleImageChoice.original(listOf("",it))}
            if(original!=null || com.makeuphouse.visualfinderlite.web.ImageSniffer.urlLooksLikeImage(url)){
                receiveUrl(token,p,original?:url);return
            }
            startActivity(SearchActivity.results(this,url).putExtra("excelToken",token).putExtra("excelSession",p.session));finish();return
        }
        if(stream.scheme!="content"){failure(IllegalArgumentException("يلزم مشاركة صورة من التطبيق باستخدام صلاحية قراءة آمنة"));return}
        lifecycleScope.launch{
            try{
                withContext(Dispatchers.IO){SessionStore(applicationContext).use{store->store.receive(token,stream,"مشاركة صورة من Google / تطبيق خارجي")}}
                GoogleReturn.forget(this@GoogleResultActivity,token)
                withContext(Dispatchers.IO){SessionStore(applicationContext).use{it.position(p.session,p.row)}}
                Toast.makeText(this@GoogleResultActivity,"أضيفت للصورة الجديدة؛ راجعها ثم اعتمدها يدويًا",Toast.LENGTH_LONG).show()
                startActivity(Intent(this@GoogleResultActivity,ExcelActivity::class.java).putExtra("session",p.session));finish()
            }catch(e:Exception){failure(e)}
        }
    }
    private fun receiveUrl(token:String,p:SessionStore.Product,url:String){
        lifecycleScope.launch{
            val temporary=File(File(filesDir,"excel_downloads").apply{mkdirs()},"${java.util.UUID.randomUUID()}.image")
            try{
                withContext(Dispatchers.IO){
                    val image=ImageDownloader(applicationContext,"Mozilla/5.0",temporary).download(url,null)
                    SessionStore(applicationContext).use{store->store.receive(token,image.uri,url);store.position(p.session,p.row)}
                }
                GoogleReturn.forget(this@GoogleResultActivity,token)
                startActivity(Intent(this@GoogleResultActivity,ExcelActivity::class.java).putExtra("session",p.session));finish()
            }catch(e:Exception){failure(e)}finally{temporary.delete()}
        }
    }
    private fun failure(e:Exception){if(!isFinishing&&!isDestroyed)AlertDialog.Builder(this).setTitle("تعذر استيراد الصورة").setMessage(e.message?:"حاول مرة أخرى").setPositiveButton("إغلاق"){_,_->finish()}.setOnCancelListener{finish()}.show()}
}
