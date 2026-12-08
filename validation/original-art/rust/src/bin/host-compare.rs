use coast_original_art::{render,panic_site};
fn main(){
    let raw=std::fs::read("src/androidTest/assets/fixtures/0.svg").expect("fixed environment fixture missing");
    let probe=std::fs::read("src/androidTest/assets/fixtures/probe.svg").expect("fixed probe missing");
    for engine in [45,50]{
        for (label,data,w,h) in [("normal",probe.as_slice(),64,64),("environment",raw.as_slice(),720,684)]{
            let result=render(data,w,h,engine);
            let status=match &result{Ok(png) if !png.is_empty()=>"OK",Ok(_)=>"EMPTY_PNG",Err(code)=>code};
            let site=panic_site();
            println!("ORIGINAL_ART_HOST platform=linux engine={} case={} result={} site={}",engine,label,status,if site.is_empty(){"none"}else{&site});
            if label=="normal" && status!="OK"{std::process::exit(1)}
        }
    }
}
