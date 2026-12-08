use jni::{JNIEnv, objects::{JObject,JByteArray}, sys::{jbyteArray,jint}};
use resvg::{tiny_skia,usvg};
use std::sync::{Arc,OnceLock};
use std::panic::{catch_unwind,AssertUnwindSafe};

type Failure = &'static str;
fn guarded<T>(code:Failure, action:impl FnOnce()->T)->Result<T,Failure>{
    catch_unwind(AssertUnwindSafe(action)).map_err(|_|code)
}
fn fonts() -> &'static Arc<usvg::fontdb::Database> {
    static FONTS: OnceLock<Arc<usvg::fontdb::Database>> = OnceLock::new();
    FONTS.get_or_init(|| {
        let mut db = usvg::fontdb::Database::new();
        db.load_fonts_dir("/system/fonts");
        db.set_sans_serif_family("Roboto");
        Arc::new(db)
    })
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
fn render(input: &[u8], w: u32, h: u32) -> Result<Vec<u8>, Failure> {
    if input.len() > 512_000 || w == 0 || h == 0 || w > 2048 || h > 2048 {return Err("RASTER_REQUEST_LIMIT");}
    let text=std::str::from_utf8(input).map_err(|_|"XML_UTF8")?;
    let xml=roxmltree::Document::parse(text).map_err(xml_failure)?;
    if xml.root_element().tag_name().name()!="svg" || xml.root_element().tag_name().namespace()!=Some("http://www.w3.org/2000/svg"){
        return Err("SVG_ROOT_NAMESPACE");
    }
    let mut opt = usvg::Options::default();
    opt.fontdb=guarded("FONT_INIT_PANIC",||fonts().clone())?;
    let tree=guarded("USVG_PARSE_PANIC",||usvg::Tree::from_data(input,&opt))?
        .map_err(|_|"USVG_PARSE")?;
    let mut pixmap=guarded("PIXMAP_ALLOC_PANIC",||tiny_skia::Pixmap::new(w,h))?
        .ok_or("PIXMAP_ALLOC")?;
    let size=tree.size();
    guarded("RESVG_RENDER_PANIC",||resvg::render(&tree,tiny_skia::Transform::from_scale(w as f32/size.width(),h as f32/size.height()),&mut pixmap.as_mut()))?;
    guarded("PNG_ENCODE_PANIC",||pixmap.encode_png())?.map_err(|_|"PNG_ENCODE")
}
#[no_mangle]
pub extern "system" fn Java_com_elementeracoast_validation_originalart_NativeRaster_renderPng(
    mut env: JNIEnv, _this: JObject, input: JByteArray, width: jint, height: jint
) -> jbyteArray {
    // This library is used only in the isolated test process. Avoid default
    // panic text (which can include input) and report only fixed stage codes.
    static HOOK:OnceLock<()>=OnceLock::new();
    HOOK.get_or_init(||std::panic::set_hook(Box::new(|_|{})));
    let result=guarded("JNI_UNEXPECTED_PANIC",||{
        let bytes=env.convert_byte_array(&input).map_err(|_|"JNI_INPUT")?;
        render(&bytes,width as u32,height as u32)
    }).and_then(|r|r);
    match result {
        Ok(png)=>match env.byte_array_from_slice(&png){
            Ok(arr)=>arr.into_raw(),
            Err(_)=>{if !env.exception_check().unwrap_or(true){let _=env.throw_new("java/lang/IllegalArgumentException","JNI_OUTPUT");}std::ptr::null_mut()}
        },
        Err(code)=>{let _=env.throw_new("java/lang/IllegalArgumentException",code);std::ptr::null_mut()}
    }
}
