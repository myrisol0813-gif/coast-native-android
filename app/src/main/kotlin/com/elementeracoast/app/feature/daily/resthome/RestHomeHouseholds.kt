package com.elementeracoast.app.feature.daily.resthome

import android.content.Context
import com.elementeracoast.app.core.auth.AndroidKeystoreAuthStore
import com.elementeracoast.app.core.local.LocalPersistence
import com.elementeracoast.app.core.local.NativeWorkspace
import com.elementeracoast.app.core.model.RestHomeContract
import com.elementeracoast.app.core.model.RestHomeEditor
import com.elementeracoast.app.core.network.CoastApiClient
import com.elementeracoast.app.core.network.CoastApiException
import com.elementeracoast.app.core.network.CoastApiErrorKind
import kotlinx.coroutines.CancellationException
import com.elementeracoast.app.core.network.CoastApiConfig
import com.elementeracoast.app.core.network.CoastHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One canonical local document, or the existing authenticated owner API.
 * Missing documents stay missing; entering a room never writes defaults. */
internal class RestHomeHouseholds(private val catalog:RestHomeContract.Catalog,
    private val local:LocalPersistence?,private val api:CoastApiClient?){
    init{require((local==null)!=(api==null))}
    suspend fun read():RestHomeContract.Household?=withContext(Dispatchers.IO){
        if(local!=null)local.readConsistent{p->p.get(KEY).takeIf{it.isNotEmpty()}?.let{RestHomeContract.decode(catalog,it)}}
        else RestHomeContract.decodeReceipt(catalog,requireNotNull(api).getRestHomeAppearance())
    }
    suspend fun save(editor:RestHomeEditor):RestHomeContract.Household =
        if(local!=null)saveLocal(editor.baseRevision,editor.document) else editor.commit(requireNotNull(api))
    /** Same validated local storage boundary for the wardrobe and device test.
     * Does not perform a network call or save a presentation pose. */
    suspend fun saveLocal(expectedRevision:Int,document:RestHomeContract.Household):RestHomeContract.Household=withContext(Dispatchers.IO){
        val p=requireNotNull(local)
        p.atomic{stage->
            val current=stage.get(KEY).takeIf{it.isNotEmpty()}?.let{RestHomeContract.decode(catalog,it)}
            require((current?.revision?:0)==expectedRevision){"形象已更新，未覆盖。"}
            val saved=RestHomeContract.validate(catalog,document.copy(revision=expectedRevision+1))
            stage.put(KEY,RestHomeContract.encode(catalog,saved))
            saved
        }
    }
    companion object{
        const val KEY="rest-home-owner"
        fun production(context:Context,catalog:RestHomeContract.Catalog):RestHomeHouseholds{
            val app=context.applicationContext
            val config=CoastApiConfig.production()
            return if(config.localTransport!=null)RestHomeHouseholds(catalog,NativeWorkspace.persistence(app),null)
            else RestHomeHouseholds(catalog,null,CoastApiClient(config,CoastHttpClient(config,AndroidKeystoreAuthStore(app)).client))
        }
    }
}

/** A read failure is not an empty household. Only a confirmed read may
 * expose an editable baseline. Original room assets remain independent. */
internal sealed interface RestHomeReadState {
    data object Loading:RestHomeReadState
    data class Ready(val document:RestHomeContract.Household?):RestHomeReadState
    data class Unavailable(val reason:Reason):RestHomeReadState
    enum class Reason(val label:String){
        AUTH("在线形象库登录状态失效（HTTP 401）"),
        FORBIDDEN("在线形象库无访问权限（HTTP 403）"),
        NOT_FOUND("在线形象接口未找到（HTTP 404）"),
        SERVER("在线形象服务暂不可用"),
        NETWORK("在线形象库连接失败或超时"),
        RESPONSE("形象库返回的数据未能确认"),
        REQUEST("在线形象库请求失败"),
        STORAGE("形象库或存储资料读取失败")
    }
    val documentOrNull get()=(this as? Ready)?.document
    val isConfirmedEmpty get()=this is Ready&&document==null
    companion object{
        suspend fun load(read:suspend ()->RestHomeContract.Household?):RestHomeReadState=try{
            Ready(read())
        }catch(e:CancellationException){throw e}
        catch(e:CoastApiException){
            Unavailable(when{
                e.status==401->Reason.AUTH
                e.status==403->Reason.FORBIDDEN
                e.status==404->Reason.NOT_FOUND
                e.kind==CoastApiErrorKind.Decode->Reason.RESPONSE
                e.kind==CoastApiErrorKind.Network->Reason.NETWORK
                e.status>=500->Reason.SERVER
                else->Reason.REQUEST
            })
        }catch(e:IllegalArgumentException){Unavailable(Reason.RESPONSE)}
        catch(e:NoSuchElementException){Unavailable(Reason.RESPONSE)}
        catch(e:Exception){Unavailable(Reason.STORAGE)}
    }
}
