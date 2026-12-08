package com.elementeracoast.app.feature.daily.resthome

import android.os.Bundle
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.elementeracoast.app.BuildConfig
import com.elementeracoast.app.core.model.RestHomeContract
import com.elementeracoast.app.feature.daily.PetScreen
import com.elementeracoast.app.ui.theme.CoastTheme
import com.elementeracoast.app.ui.theme.CoastThemePreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** Only in the explicitly selected trial source set. No full shell, login,
 * provider setup, WorkManager, import, remote API, or existing workspace. */
class OfflineTrialActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        check(BuildConfig.REST_HOME_OFFLINE_TRIAL&&packageName=="com.elementeracoast.app.resthometrial")
        check(checkSelfPermission(android.Manifest.permission.INTERNET)==PackageManager.PERMISSION_DENIED)
        check(!BuildConfig.LOCAL_DREAM_EXECUTION_ENABLED&&!BuildConfig.LOCAL_DREAM_PLAN_EXECUTION_ENABLED)
        setContent {
            CoastTheme(CoastThemePreset.CoastDefault){
                var ready by remember{mutableStateOf(false)}
                var failed by remember{mutableStateOf(false)}
                var entered by remember{mutableStateOf(true)}
                LaunchedEffect(Unit){
                    try{
                        withContext(Dispatchers.IO){
                            val art=RestHomeArtwork(applicationContext)
                            val version=art.catalog.version
                            // Identical synthetic validation fixture, never an imported user document.
                            val model=RestHomeContract.Appearance("test-model","Validation model","penguin",version,"blue",
                                variant="rockhopper",colors=mapOf("eye" to "#7d376d"),glasses="round",neck="scarf",
                                glassesColor="#227b8d",neckColor="#b53645")
                            val human=RestHomeContract.Appearance("test-human","Validation human","cat",version,"default",
                                colors=mapOf("fur" to "#e5d5aa"),glasses="square",glassesColor="#7952aa")
                            val fixture=RestHomeContract.validate(art.catalog,RestHomeContract.Household(
                                appearances=listOf(model,human),bindings=mapOf("model" to model.id,"human" to human.id),humanEnabled=true))
                            val store=RestHomeHouseholds.production(applicationContext,art.catalog)
                            val existing=store.read()
                            if(existing==null)check(store.saveLocal(0,fixture)==fixture)
                            // No reset/overwrite of an existing document, no migration from another app.
                            check(store.read()==fixture){"Unexpected trial household"}
                        }
                        ready=true
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){failed=true}
                }
                Surface(Modifier.fillMaxSize()){
                    Column(Modifier.fillMaxSize()){
                        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),
                            verticalAlignment=Alignment.CenterVertically){
                            Column(Modifier.weight(1f)){
                                Text("海岸休憩箱",style=MaterialTheme.typography.titleLarge)
                                Text("独立离线试装 · 合成双宠 · 非正式版",style=MaterialTheme.typography.bodySmall)
                            }
                            if(ready)TextButton(onClick={entered=!entered}){Text(if(entered)"离开休憩箱" else "进入休憩箱")}
                        }
                        Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){
                            when{
                                failed->Text("试装初始化未通过。未覆盖任何资料。")
                                !ready->CircularProgressIndicator()
                                entered->PetScreen()
                                else->Text("休憩箱已关闭。")
                            }
                        }
                    }
                }
            }
        }
    }
}
