use jni::{JNIEnv, objects::{JObject,JByteArray}, sys::{jbyteArray,jint}};
use resvg::{tiny_skia,usvg};
use std::sync::{Arc,OnceLock};

fn fonts() -> &'static Arc<usvg::fontdb::Database> {
    static FONTS: OnceLock<Arc<usvg::fontdb::Database>> = OnceLock::new();
    FONTS.get_or_init(|| {
        let mut db = usvg::fontdb::Database::new();
        db.load_fonts_dir("/system/fonts");
        db.set_sans_serif_family("Roboto");
        Arc::new(db)
    })
}
fn render(input: &[u8], w: u32, h: u32) -> Result<Vec<u8>, String> {
    if input.len() > 512_000 || w == 0 || h == 0 || w > 2048 || h > 2048 { return Err("invalid raster request".into()); }
    let mut opt = usvg::Options::default();
    opt.fontdb = fonts().clone();
    let tree = usvg::Tree::from_data(input, &opt).map_err(|e| e.to_string())?;
    let mut pixmap = tiny_skia::Pixmap::new(w,h).ok_or("pixmap allocation failed")?;
    let size = tree.size();
    resvg::render(&tree, tiny_skia::Transform::from_scale(w as f32/size.width(),h as f32/size.height()), &mut pixmap.as_mut());
    pixmap.encode_png().map_err(|e| e.to_string())
}
#[no_mangle]
pub extern "system" fn Java_com_elementeracoast_validation_originalart_NativeRaster_renderPng(
    mut env: JNIEnv, _this: JObject, input: JByteArray, width: jint, height: jint
) -> jbyteArray {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let bytes = env.convert_byte_array(&input).map_err(|e|e.to_string())?;
        render(&bytes, width as u32, height as u32)
    }));
    match result {
        Ok(Ok(png)) => match env.byte_array_from_slice(&png) {
            Ok(arr)=>arr.into_raw(), Err(_)=>std::ptr::null_mut()
        },
        _ => { let _=env.throw_new("java/lang/IllegalArgumentException","native SVG raster failed"); std::ptr::null_mut() }
    }
}
