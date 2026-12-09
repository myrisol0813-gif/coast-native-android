package com.elementeracoast.app.feature.daily.resthome
import android.content.Context
import com.elementeracoast.app.core.auth.AndroidKeystoreAuthStore
import com.elementeracoast.app.core.local.LocalPersistence
import com.elementeracoast.app.core.local.NativeWorkspace
import com.elementeracoast.app.core.local.LocalSideRecords
import com.elementeracoast.app.core.model.RestFurniture
import com.elementeracoast.app.core.model.RestHomeContract
import com.elementeracoast.app.core.network.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

internal class RestFurnitureRepository(private val catalog:RestHomeContract.Catalog,private val local:LocalPersistence?,private val api:CoastApiClient?){
    data class Receipt(val revision:Int,val layout:RestFurniture.Layout?)
    private fun receipt(room:String,v:JsonObject):Receipt{
        require(v["ok"]?.jsonPrimitive?.booleanOrNull==true)
        val rev=v.getValue("revision").jsonPrimitive.int
        val layout=v.getValue("layout").takeIf{it!=JsonNull}?.let{RestFurniture.decode(catalog,it.toString())}
        require(rev>=0&&(layout?.revision?:0)==rev&&(layout==null||layout.id==room))
        return Receipt(rev,layout)
    }
    suspend fun read(room:String):Receipt=withContext(Dispatchers.IO){
        if(local!=null)local.readConsistent{p->val v=p.get(RestFurniture.key(room)).takeIf{it.isNotEmpty()}?.let{RestFurniture.decode(catalog,it)};Receipt(v?.revision?:0,v)}
        else receipt(room,requireNotNull(api).getRestFurniture(room))
    }
    suspend fun save(expected:Int,v:RestFurniture.Layout):RestFurniture.Layout=withContext(Dispatchers.IO){
        val next=RestFurniture.validate(catalog,v.copy(revision=expected+1))
        if(local!=null)local.atomic{p->
            val key=RestFurniture.key(v.id);val prior=p.get(key).takeIf{it.isNotEmpty()}?.let{RestFurniture.decode(catalog,it)}
            require((prior?.revision?:0)==expected){"房间已更新；未覆盖。"}
            for(i in next.instances){val target=i.targetId?:continue;if(prior?.instances?.any{it.id==i.id&&it.association==i.association&&it.targetId==target}==true)continue
                val side=LocalSideRecords(p);val valid=if(i.association=="library")side.books().any{it.jsonObject["id"]?.jsonPrimitive?.contentOrNull==target} else side.treasureRows("all","","","",0,target).getValue("items").jsonArray.any{it.jsonObject["id"]?.jsonPrimitive?.contentOrNull==target}
                require(valid){"新关联资料不存在或不可访问。"}
            }
            p.put(key,RestFurniture.encode(catalog,next));next
        }else{
            val result=receipt(v.id,requireNotNull(api).putRestFurniture(v.id,expected,Json.parseToJsonElement(RestFurniture.encode(catalog,next)).jsonObject))
            require(result.layout==next){"家具保存结果未确认"};next
        }
    }
    companion object{
        fun production(context:Context,catalog:RestHomeContract.Catalog):RestFurnitureRepository{
            val app=context.applicationContext;val config=CoastApiConfig.production()
            return if(config.localTransport!=null)RestFurnitureRepository(catalog,NativeWorkspace.persistence(app),null)
            else RestFurnitureRepository(catalog,null,CoastApiClient(config,CoastHttpClient(config,AndroidKeystoreAuthStore(app)).client))
        }
    }
}
