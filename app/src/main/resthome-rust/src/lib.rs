use jni::{JNIEnv, objects::{JObject,JByteArray}, sys::{jbyteArray,jint,jstring,jlongArray}};
use std::sync::{Arc,OnceLock};
use std::cell::{RefCell,Cell};
use std::time::Instant;
use std::panic::{catch_unwind,AssertUnwindSafe};

type Failure = &'static str;
thread_local!{
    static SITE:RefCell<String>=RefCell::new(String::from("none"));
    static TIMINGS:Cell<[i64;5]>=Cell::new([0;5]);
}
fn timed<T>(index:usize,f:impl FnOnce()->T)->T{
    let start=Instant::now();
    let result=f();
    TIMINGS.with(|t|{let mut a=t.get();a[index]=start.elapsed().as_nanos().min(i64::MAX as u128) as i64;t.set(a);});
    result
}
pub fn panic_site()->String{SITE.with(|s|s.borrow().clone())}
fn clear_site(){SITE.with(|s|s.borrow_mut().clear());}
fn install_hook(){
    static HOOK:OnceLock<()>=OnceLock::new();
    HOOK.get_or_init(||std::panic::set_hook(Box::new(|info|{
        // Do not inspect or print the panic payload, stack addresses, paths
        // to user files, environment variables or SVG text.
        let site=info.location().map(|l|{
            let file=l.file().replace('\\',"/");
            let parts:Vec<_>=file.split('/').collect();
            let known=parts.iter().position(|p|["resvg-","usvg-","tiny-skia-","tiny-skia-path-","roxmltree-","png-","fontdb-","skrifa-","harfrust-","kurbo-"].iter().any(|prefix|p.starts_with(prefix)));
            let path=known.map(|i|parts[i..].join("/")).unwrap_or_else(||{
                if file.ends_with("src/lib.rs"){"local/src/lib.rs".into()}else{"other".into()}
            });
            let safe=if path.len()<160 && path.chars().all(|c|c.is_ascii_alphanumeric()||"/-._".contains(c)){path}else{"other".into()};
            format!("{}:{}:{}",safe,l.line(),l.column())
        }).unwrap_or_else(||"unknown".into());
        SITE.with(|s|*s.borrow_mut()=site);
    })));
}
fn guarded<T>(code:Failure,action:impl FnOnce()->T)->Result<T,Failure>{
    catch_unwind(AssertUnwindSafe(action)).map_err(|_|code)
}
fn xml_failure(e:roxmltree::Error)->Failure{
    use roxmltree::Error::*;
    match e {
        DuplicatedNamespace(..)=>"XML_DUPLICATED_NAMESPACE",
        DuplicatedAttribute(..)=>"XML_DUPLICATED_ATTRIBUTE",
        UnknownNamespace(..)=>"XML_UNKNOWN_NAMESPACE",
        UnexpectedXmlUri(..)|UnexpectedXmlnsUri(..)|InvalidXmlPrefixUri(..)|InvalidElementNamePrefix(..)=>"XML_INVALID_NAMESPACE",
        NoRootNode|UnclosedRootNode|UnexpectedCloseTag(..)=>"XML_ROOT_STRUCTURE",
        DtdDetected=>"XML_DTD",
        UnexpectedDeclaration(..)=>"XML_DECLARATION",
        InvalidAttributeValue(..)=>"XML_INVALID_ATTRIBUTE",
        NonXmlChar(..)|InvalidChar(..)|InvalidChar2(..)=>"XML_INVALID_CHAR",
        _=>"XML_PARSE_OTHER",
    }
}

fn validate(input:&[u8],w:u32,h:u32)->Result<(),Failure>{
    if input.len()>512_000||w==0||h==0||w>2048||h>2048{return Err("RASTER_REQUEST_LIMIT");}
    let text=std::str::from_utf8(input).map_err(|_|"XML_UTF8")?;
    let xml=roxmltree::Document::parse(text).map_err(xml_failure)?;
    if xml.root_element().tag_name().name()!="svg"||xml.root_element().tag_name().namespace()!=Some("http://www.w3.org/2000/svg"){return Err("SVG_ROOT_NAMESPACE");}
    Ok(())
}
macro_rules! engine {
    ($module:ident,$renderer:ident)=>{
        mod $module{
            use super::*;
            use $renderer::{tiny_skia,usvg};
            fn fonts()->&'static Arc<usvg::fontdb::Database>{
                static FONTS:OnceLock<Arc<usvg::fontdb::Database>>=OnceLock::new();
                FONTS.get_or_init(||{
                    let mut db=usvg::fontdb::Database::new();
                    #[cfg(target_os="android")]
                    {db.load_fonts_dir("/system/fonts");db.set_sans_serif_family("Roboto");}
                    #[cfg(not(target_os="android"))]
                    {db.load_system_fonts();db.set_sans_serif_family("DejaVu Sans");}
                    Arc::new(db)
                })
            }
            pub(super) fn render(input:&[u8],w:u32,h:u32)->Result<Vec<u8>,Failure>{
                let mut opt=usvg::Options::default();
                opt.fontdb=timed(1,||guarded("FONT_INIT_PANIC",||fonts().clone()))?;
                let tree=timed(2,||guarded("USVG_PARSE_PANIC",||usvg::Tree::from_data(input,&opt)))?.map_err(|_|"USVG_PARSE")?;
                let mut pixmap=guarded("PIXMAP_ALLOC_PANIC",||tiny_skia::Pixmap::new(w,h))?.ok_or("PIXMAP_ALLOC")?;
                let size=tree.size();
                timed(3,||guarded("RESVG_RENDER_PANIC",||$renderer::render(&tree,tiny_skia::Transform::from_scale(w as f32/size.width(),h as f32/size.height()),&mut pixmap.as_mut())))?;
                timed(4,||guarded("PNG_ENCODE_PANIC",||pixmap.encode_png()))?.map_err(|_|"PNG_ENCODE")
            }
        }
    }
}
engine!(candidate,resvg_new);

/// Select explicitly; never fall back to the other engine or omit an effect.
pub fn render(input:&[u8],w:u32,h:u32,version:i32)->Result<Vec<u8>,Failure>{
    install_hook();clear_site();
    TIMINGS.with(|t|t.set([0;5]));
    timed(0,||validate(input,w,h))?;
    match version{
        50=>candidate::render(input,w,h),
        _=>Err("ENGINE_UNKNOWN"),
    }
}
#[no_mangle]
pub extern "system" fn Java_com_elementeracoast_app_feature_daily_resthome_NativeRaster_renderPng(
    mut env:JNIEnv,_this:JObject,input:JByteArray,width:jint,height:jint,version:jint
)->jbyteArray{
    install_hook();clear_site();
    let result=guarded("JNI_UNEXPECTED_PANIC",||{
        let bytes=env.convert_byte_array(&input).map_err(|_|"JNI_INPUT")?;
        render(&bytes,width as u32,height as u32,version)
    }).and_then(|r|r);
    match result{
        Ok(png)=>match env.byte_array_from_slice(&png){
            Ok(arr)=>arr.into_raw(),
            Err(_)=>{if !env.exception_check().unwrap_or(true){let _=env.throw_new("java/lang/IllegalArgumentException","JNI_OUTPUT");}std::ptr::null_mut()}
        },
        Err(code)=>{let _=env.throw_new("java/lang/IllegalArgumentException",code);std::ptr::null_mut()}
    }
}
#[no_mangle]
pub extern "system" fn Java_com_elementeracoast_app_feature_daily_resthome_NativeRaster_lastPanicSite(
    env:JNIEnv,_this:JObject
)->jstring{
    env.new_string(panic_site()).map(|s|s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_elementeracoast_app_feature_daily_resthome_NativeRaster_lastRenderTimings(
    env:JNIEnv,_this:JObject
)->jlongArray{
    let values=TIMINGS.with(|t|t.get());
    match env.new_long_array(5){
        Ok(a)=>if env.set_long_array_region(&a,0,&values).is_ok(){a.into_raw()}else{std::ptr::null_mut()},
        Err(_)=>std::ptr::null_mut(),
    }
}
