package com.elementeracoast.app.feature.shell
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.elementeracoast.app.core.local.*
import com.elementeracoast.app.core.remote.*
import com.elementeracoast.app.core.model.ConversationContextSettings
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotebookDeviceTest {
    @Test fun realMemoryEntryAndOldCandidate(){
        val inst=InstrumentationRegistry.getInstrumentation();val ctx=inst.targetContext;val d=UiDevice.getInstance(inst)
        check(NativeWorkspace.select(ctx,true));NativeWorkspace.initialize(ctx)
        val s=NativeWorkspace.persistence(ctx);val cache=RemoteCacheStore(s)
        cache.putConversations(listOf(RemoteConversation("notebook-fixture","Synthetic notebook")))
        val grant=s.atomic{LocalNotebookStore(it).patch(buildJsonObject{put("expected_revision",1);put("mode","candidate");put("confirm_write",true)})}
        for(i in 1..3){
            cache.putHistory("notebook-fixture",RemoteHistory(conversationId="notebook-fixture",contextSettings=ConversationContextSettings(localModelWriteEnabled=true),turns=listOf(RemoteTurn("t"+i,user=RemoteUserBranch(variants=listOf(RemoteVariant("u"+i,"synthetic input")))))))
            val p=s.atomic{LocalNotebookStore(it).append("notebook-fixture","t"+i,"u"+i,"fixture/model","call"+i,buildJsonObject{put("body","Synthetic paper "+i)},grant)}
            if(i!=1)s.atomic{LocalNotebookStore(it).resolve(p.getValue("id").jsonPrimitive.content,"confirm")}
        }
        val before=LocalNotebookStore(s).archivePapers()
        ctx.startActivity(requireNotNull(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        fun control(label:String):UiObject2 {
            repeat(150){(d.findObject(By.desc(label))?:d.findObject(By.text(label)))?.let{if(it.visibleBounds.height()>0)return it};Thread.sleep(200)}
            error("missing notebook control: "+label)
        }
        control("打开侧边栏").click();control("轨迹 / 记忆").click();control("全局摘录").click()
        control("Synthetic paper 3")
        repeat(4){if(!d.hasObject(By.text("同意写入")))d.swipe(d.displayWidth/2,d.displayHeight*3/4,d.displayWidth/2,d.displayHeight/3,20)}
        control("同意写入").click()
        repeat(80){if(LocalNotebookStore(s).archivePapers().last().status!="confirmed")Thread.sleep(100)}
        val after=LocalNotebookStore(s).archivePapers()
        assertEquals(before.map{it.id},after.map{it.id});assertEquals("confirmed",after.last().status);assertEquals(before.last().createdAt,after.last().createdAt)
        inst.sendStatus(2,android.os.Bundle().apply{putString("coast_checkpoint","NOTEBOOK_NATIVE_REAL_MEMORY_ENTRY_OK")})
    }
}