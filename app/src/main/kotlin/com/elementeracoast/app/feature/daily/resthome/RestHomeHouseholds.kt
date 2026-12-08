package com.elementeracoast.app.feature.daily.resthome

import android.content.Context
import com.elementeracoast.app.BuildConfig
import com.elementeracoast.app.core.local.FileLocalPersistence
import java.io.File
import com.elementeracoast.app.core.auth.AndroidKeystoreAuthStore
import com.elementeracoast.app.core.local.LocalPersistence
import com.elementeracoast.app.core.local.NativeWorkspace
import com.elementeracoast.app.core.model.RestHomeContract
import com.elementeracoast.app.core.network.CoastApiClient
import com.elementeracoast.app.core.network.CoastApiConfig
import com.elementeracoast.app.core.network.CoastHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

/** One canonical local document, or the existing authenticated owner API.
 * Missing documents stay missing; entering a room never writes defaults. */
internal class RestHomeHouseholds(private val catalog:RestHomeContract.Catalog,
    private val local:LocalPersistence?,private val api:CoastApiClient?){
    init{require((local==null)!=(api==null))}
    suspend fun read():RestHomeContract.Household?=withContext(Dispatchers.IO){
        if(local!=null)local.readConsistent{p->p.get(KEY).takeIf{it.isNotEmpty()}?.let{RestHomeContract.decode(catalog,it)}}
        else {
            val response=requireNotNull(api).getRestHomeAppearance()
            val revision=response.getValue("revision").jsonPrimitive.int
            val value=response.getValue("household")
            require((value==JsonNull)==(revision==0))
            if(value==JsonNull)null else RestHomeContract.decode(catalog,value.toString()).also{require(it.revision==revision)}
        }
    }
    /** Same validated local storage boundary for the future wardrobe and device test.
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
            if(BuildConfig.REST_HOME_OFFLINE_TRIAL){
                check(app.packageName=="com.elementeracoast.app.resthometrial")
                return RestHomeHouseholds(catalog,FileLocalPersistence(File(app.noBackupFilesDir,"rest-home-trial-v1")),null)
            }
            val config=CoastApiConfig.production()
            return if(config.localTransport!=null)RestHomeHouseholds(catalog,NativeWorkspace.persistence(app),null)
            else RestHomeHouseholds(catalog,null,CoastApiClient(config,CoastHttpClient(config,AndroidKeystoreAuthStore(app)).client))
        }
    }
}
