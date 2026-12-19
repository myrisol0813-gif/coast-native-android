package com.elementeracoast.app.core.local

import android.content.Context
import java.io.File

/** Remove only retired independent-notebook and pet data from the active installation.
 * Ordinary excerpts and all source chat and portrait text retain their original IDs and bytes. */
internal object RetiredCoastFeatures {
    private const val NOTEBOOK_LAST="local.notebook.last.v1"
    private val keys=setOf("local.notebook.settings.v1",NOTEBOOK_LAST,
        "rest-home-owner","rest-furniture:living","rest-furniture:study","rest-furniture:bedroom")

    fun cleanStore(store:FileLocalPersistence){
        if(keys.none{store.get(it).isNotEmpty()}&&!LocalRestJournal(store).hasPetRecords())return
        store.atomicDelete(::apply)
    }

    internal fun apply(store:LocalPersistence){
        // Legacy data uses hashed filenames. The saved last paper number is the volume boundary.
        val last=store.get(NOTEBOOK_LAST,"0").toInt().also{require(it>=0)}
        val volumeCount=if(last==0)0 else (last-1)/100+1
        for(volume in 1..volumeCount)store.remove("local.notebook.volume.v1.$volume")
        LocalRestJournal(store).retirePetRecords()
        keys.forEach(store::remove)
    }

    fun cleanDeviceCopies(context:Context){
        context.deleteSharedPreferences("coast_desktop_pet_v1")
        context.deleteSharedPreferences("coast-notebook-ui")
        // Dedicated cache; never resolve through shared media or the original-art source.
        File(context.noBackupFilesDir,"rest-home-private-png-v1").takeIf{it.exists()}?.deleteRecursively()
    }
}
