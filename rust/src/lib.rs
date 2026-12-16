use std::ffi::{c_char, c_int, c_void, CStr, CString};
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::PathBuf;
use std::slice;

use vtpaul::cp1252;
use vtpaul::engine::Engine;
use vtpaul::engine_spa::EngineSpa;
use vtpaul::lang::Lang;
use vtpaul::voices;

enum InnerEngine {
    Eng(Engine),
    Spa(EngineSpa),
}

pub struct VtnsHandle {
    inner: InnerEngine,
}

pub type VtnsAudioCb = extern "C" fn(ctx: *mut c_void, pcm: *const i16, n_samples: usize) -> c_int;

unsafe fn write_err(err_buf: *mut c_char, err_cap: usize, msg: &str) {
    if err_buf.is_null() || err_cap == 0 {
        return;
    }
    let bytes = msg.as_bytes();
    let max = err_cap - 1;
    let mut n = bytes.len().min(max);
    // Avoid splitting multi-byte UTF-8 sequence or embedding NUL bytes.
    while n > 0 && !std::str::from_utf8(&bytes[..n]).is_ok() {
        n -= 1;
    }
    let dst = slice::from_raw_parts_mut(err_buf as *mut u8, err_cap);
    for i in 0..n {
        dst[i] = if bytes[i] == 0 { b' ' } else { bytes[i] };
    }
    dst[n] = 0;
}

unsafe fn cstr_to_str<'a>(p: *const c_char) -> Result<&'a str, &'static str> {
    if p.is_null() {
        return Err("null string pointer");
    }
    CStr::from_ptr(p).to_str().map_err(|_| "invalid UTF-8 string")
}

fn push_json_str(out: &mut String, s: &str) {
    out.push('"');
    for ch in s.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => {
                use std::fmt::Write;
                let _ = write!(out, "\\u{:04x}", c as u32);
            }
            c => out.push(c),
        }
    }
    out.push('"');
}

/// Frees a C string previously allocated by `vtns_scan_voices`.
#[no_mangle]
pub unsafe extern "C" fn vtns_free_str(s: *mut c_char) {
    if !s.is_null() {
        drop(CString::from_raw(s));
    }
}

/// Discovers VoiceText installs under `root_dir` (up to depth 2) and returns a JSON array string.
/// Caller must free the returned string with `vtns_free_str`.
#[no_mangle]
pub unsafe extern "C" fn vtns_scan_voices(root_dir: *const c_char) -> *mut c_char {
    let res = catch_unwind(AssertUnwindSafe(|| -> String {
        let Ok(root) = cstr_to_str(root_dir) else {
            return "[]".to_string();
        };
        let found = voices::find(&[PathBuf::from(root)]);
        let mut json = String::from("[");
        for (i, v) in found.iter().enumerate() {
            if i > 0 {
                json.push(',');
            }
            json.push('{');
            json.push_str("\"id\":");
            push_json_str(&mut json, &v.id);
            json.push_str(",\"key\":");
            push_json_str(&mut json, v.key);
            json.push_str(",\"name\":");
            push_json_str(&mut json, v.name);
            json.push_str(",\"label\":");
            push_json_str(&mut json, &v.label);
            json.push_str(",\"lang\":");
            push_json_str(&mut json, match v.lang { Lang::Eng => "en-US", Lang::Spa => "es-US" });
            json.push_str(",\"era\":");
            push_json_str(&mut json, v.era);
            json.push_str(",\"root\":");
            push_json_str(&mut json, &v.root.to_string_lossy());
            json.push_str(",\"dir\":");
            push_json_str(&mut json, &v.dir);
            json.push_str(",\"isSpa\":");
            json.push_str(if v.lang == Lang::Spa { "true" } else { "false" });
            json.push('}');
        }
        json.push(']');
        json
    }));
    let json = res.unwrap_or_else(|_| "[]".to_string());
    CString::new(json).unwrap_or_default().into_raw()
}

/// Opens a VoiceText engine for `(root_dir, voice_dir)`. Returns null on error.
#[no_mangle]
pub unsafe extern "C" fn vtns_open(
    root_dir: *const c_char,
    voice_dir: *const c_char,
    is_spa: c_int,
    err_buf: *mut c_char,
    err_cap: usize,
) -> *mut VtnsHandle {
    let res = catch_unwind(AssertUnwindSafe(|| -> Result<VtnsHandle, String> {
        let root = cstr_to_str(root_dir).map_err(str::to_string)?;
        let dir = cstr_to_str(voice_dir).map_err(str::to_string)?;
        let root_path = PathBuf::from(root);
        let inner = if is_spa != 0 {
            InnerEngine::Spa(EngineSpa::open(&root_path).map_err(|e| format!("{}: {e}", root_path.display()))?)
        } else {
            InnerEngine::Eng(Engine::open_voice(&root_path, dir).map_err(|e| format!("{}: {e}", root_path.display()))?)
        };
        Ok(VtnsHandle { inner })
    }));
    match res {
        Ok(Ok(h)) => Box::into_raw(Box::new(h)),
        Ok(Err(msg)) => {
            write_err(err_buf, err_cap, &msg);
            std::ptr::null_mut()
        }
        Err(_) => {
            write_err(err_buf, err_cap, "native panic while opening voice");
            std::ptr::null_mut()
        }
    }
}

/// Closes and frees an engine handle created by `vtns_open`.
#[no_mangle]
pub unsafe extern "C" fn vtns_close(h: *mut VtnsHandle) {
    if !h.is_null() {
        drop(Box::from_raw(h));
    }
}

fn synth_one(
    inner: &mut InnerEngine,
    utf8_chunk: &[u8],
    raw: bool,
    x64: bool,
    pitch: i32,
    speed: i32,
    volume: i32,
    sent_pause: i32,
    comma_pause: i32,
    emphasis: i32,
    cb_ctx: *mut c_void,
    cb: Option<VtnsAudioCb>,
) -> Result<bool, String> {
    if String::from_utf8_lossy(utf8_chunk).trim().is_empty() {
        return Ok(true);
    }
    let bytes = if raw { utf8_chunk.to_vec() } else { cp1252::from_utf8(utf8_chunk) };
    let pcm = match inner {
        InnerEngine::Eng(e) => {
            e.set_x64(x64);
            e.set_params(pitch, speed, volume, sent_pause, comma_pause, emphasis);
            e.speak(&bytes).map_err(|err| err.to_string())?
        }
        InnerEngine::Spa(e) => {
            e.set_params(pitch, speed, volume, sent_pause, comma_pause, emphasis);
            e.speak(&bytes).map_err(|err| err.to_string())?
        }
    };
    if let Some(f) = cb {
        for slice in pcm.chunks(2048) {
            if f(cb_ctx, slice.as_ptr(), slice.len()) != 0 {
                return Ok(false);
            }
        }
    }
    Ok(true)
}

/// Synthesizes `text_utf8[..text_len]` and delivers 16 kHz mono i16 chunks to `cb`.
/// Returns `0` on completion or stop, `-1` on failure.
#[no_mangle]
pub unsafe extern "C" fn vtns_speak(
    h: *mut VtnsHandle,
    text_utf8: *const u8,
    text_len: usize,
    x64: c_int,
    raw: c_int,
    pitch: c_int,
    speed: c_int,
    volume: c_int,
    sent_pause: c_int,
    comma_pause: c_int,
    emphasis: c_int,
    cb_ctx: *mut c_void,
    cb: Option<VtnsAudioCb>,
    err_buf: *mut c_char,
    err_cap: usize,
) -> c_int {
    if h.is_null() {
        write_err(err_buf, err_cap, "null engine handle");
        return -1;
    }
    if text_utf8.is_null() || text_len == 0 {
        return 0;
    }
    let input = slice::from_raw_parts(text_utf8, text_len);
    let res = catch_unwind(AssertUnwindSafe(|| -> Result<(), String> {
        let handle = &mut *h;
        if input.len() > 600 && input.contains(&b'\n') {
            for line in input.split(|&b| b == b'\n') {
                if !synth_one(
                    &mut handle.inner,
                    line,
                    raw != 0,
                    x64 != 0,
                    pitch,
                    speed,
                    volume,
                    sent_pause,
                    comma_pause,
                    emphasis,
                    cb_ctx,
                    cb,
                )? {
                    break;
                }
            }
        } else {
            let _ = synth_one(
                &mut handle.inner,
                input,
                raw != 0,
                x64 != 0,
                pitch,
                speed,
                volume,
                sent_pause,
                comma_pause,
                emphasis,
                cb_ctx,
                cb,
            )?;
        }
        Ok(())
    }));
    match res {
        Ok(Ok(())) => 0,
        Ok(Err(msg)) => {
            write_err(err_buf, err_cap, &msg);
            -1
        }
        Err(_) => {
            write_err(err_buf, err_cap, "native panic during synthesis");
            -1
        }
    }
}
