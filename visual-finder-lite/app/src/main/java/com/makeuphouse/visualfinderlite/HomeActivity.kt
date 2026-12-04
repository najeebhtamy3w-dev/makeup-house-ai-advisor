package com.makeuphouse.visualfinderlite

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.makeuphouse.visualfinderlite.excel.SessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Excel-first entry point. The proven standalone image workflow stays in MainActivity. */
class HomeActivity:ComponentActivity(){
    private lateinit var resume:Button
    private lateinit var progress:TextView
    private var session:String?=null
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;layoutDirection=View.LAYOUT_DIRECTION_RTL;setPadding(dp(22),dp(24),dp(22),dp(20))}
        val root=ScrollView(this).apply{setBackgroundColor(getColor(R.color.ivory));isFillViewport=true;addView(body)}
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root){v,i->val b=i.getInsets(WindowInsetsCompat.Type.systemBars());v.updatePadding(top=b.top,bottom=b.bottom,left=b.left,right=b.right);i}
        fun title(value:String,size:Float,color:Int){body.addView(TextView(this).apply{text=value;textSize=size;gravity=android.view.Gravity.CENTER;setTextColor(getColor(color));setPadding(0,dp(6),0,dp(8));setTypeface(if(value=="MAKEUP HOUSE")android.graphics.Typeface.SERIF else typeface,android.graphics.Typeface.BOLD)})}
        title("MAKEUP HOUSE",27f,R.color.burgundy)
        title("VISUAL FINDER LITE V2.1",14f,R.color.gold)
        title("صور أفضل • بياناتك محفوظة",15f,R.color.charcoal_soft)
        fun button(label:String,style:Int=R.style.Btn_Outline,action:()->Unit):Button{
            return Button(this,null,0,style).apply{
                val icon=when(label){"استيراد ملف Excel"->android.R.drawable.ic_menu_upload;"استئناف جلسة العمل السابقة"->android.R.drawable.ic_media_play;"إدارة جلسات العمل"->android.R.drawable.ic_menu_agenda;"التقارير"->android.R.drawable.ic_menu_info_details;"خروج"->android.R.drawable.ic_lock_power_off;else->android.R.drawable.ic_menu_search}
                val drawable=getDrawable(icon)!!.mutate().apply{setTint(getColor(if(style==R.style.Btn_Primary)R.color.white else R.color.burgundy))}
                setCompoundDrawablesRelativeWithIntrinsicBounds(drawable,null,null,null);compoundDrawablePadding=dp(8)
                text=label;isAllCaps=false;setOnClickListener{action()};body.addView(this,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)})}
        }
        button("استيراد ملف Excel",R.style.Btn_Primary){openExcel(importing=true)}
        resume=button("استئناف جلسة العمل السابقة",R.style.Btn_Gold){session?.let{openExcel(it)}}.apply{isEnabled=false}
        progress=TextView(this).apply{text="جارٍ قراءة الجلسة السابقة…";gravity=android.view.Gravity.CENTER;setTextColor(getColor(R.color.charcoal_soft));body.addView(this)}
        button("إدارة جلسات العمل"){openExcel()}
        button("التقارير"){
            lifecycleScope.launch{
                try{
                    val sessions=withContext(Dispatchers.IO){SessionStore(applicationContext).use{it.sessions()}}
                    if(sessions.isEmpty())Toast.makeText(this@HomeActivity,"استورد ملف Excel أولًا",Toast.LENGTH_LONG).show()
                    else AlertDialog.Builder(this@HomeActivity).setTitle("تقارير جلسة العمل").setItems(sessions.map{"${it.name} • ${it.sheetName}"}.toTypedArray()){_,i->openExcel(sessions[i].id,reports=true)}.setNegativeButton("إلغاء",null).show()
                }catch(e:Exception){showError(e)}
            }
        }
        button("البحث المستقل عن صور المنتجات"){startActivity(Intent(this,MainActivity::class.java))}
        button("خروج"){exit()}
        onBackPressedDispatcher.addCallback(this,object:OnBackPressedCallback(true){override fun handleOnBackPressed()=exit()})
    }
    override fun onResume(){
        super.onResume()
        lifecycleScope.launch{
            try{
                val snapshot=withContext(Dispatchers.IO){
                    SessionStore(applicationContext).use{store->
                        val sessions=store.sessions()
                        val last=getSharedPreferences("excel_ui",MODE_PRIVATE).getString("lastSession",null)
                        val selected=sessions.firstOrNull{it.id==last}?:sessions.firstOrNull()
                        selected?.let{s->val rows=store.list(s.id);Triple(s,rows.size,rows.count{it.approved!=null})}
                    }
                }
                session=snapshot?.first?.id;resume.isEnabled=session!=null
                progress.text=if(snapshot==null)"لا توجد جلسة سابقة"else "${snapshot.first.name}\n${snapshot.third}/${snapshot.second} • ${if(snapshot.second==0)0 else snapshot.third*100/snapshot.second}% مكتمل • صف ${snapshot.first.current}"
            }catch(e:Exception){progress.text="تعذرت قراءة التقدم؛ افتح إدارة الجلسات للمحاولة";resume.isEnabled=false}
        }
    }
    private fun openExcel(id:String?=null,importing:Boolean=false,reports:Boolean=false){startActivity(Intent(this,ExcelActivity::class.java).putExtra("session",id).putExtra("import",importing).putExtra("reports",reports))}
    private fun exit(){AlertDialog.Builder(this).setMessage(R.string.exit_confirm).setPositiveButton(R.string.exit_app){_,_->finish()}.setNegativeButton(R.string.exit_cancel,null).show()}
    private fun showError(e:Exception){AlertDialog.Builder(this).setTitle("تعذر فتح التقارير").setMessage(e.message?:"حاول مرة أخرى").setPositiveButton("إغلاق",null).show()}
    private fun dp(v:Int)=(v*resources.displayMetrics.density+0.5f).toInt()
}
