use aes_gcm::{aead::{Aead, KeyInit}, Aes256Gcm, Nonce};
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jlong, jstring, JNI_FALSE};
use jni::JNIEnv;
use once_cell::sync::OnceCell;
use rand::RngCore;
use rusqlite::{params, Connection, Params};
use serde::Serialize;
use sha2::{Digest, Sha256};
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};

struct AppState { conn: Mutex<Connection>, cipher: Aes256Gcm }
static STATE: OnceCell<AppState> = OnceCell::new();

#[derive(Serialize)]
struct ClipItem { id: i64, content: String, kind: String, pinned: bool, created_at: i64 }

fn get_string(env: &mut JNIEnv, s: JString) -> Option<String> {
    env.get_string(&s).ok().map(Into::into)
}

fn run<P: Params>(sql: &str, p: P) -> jboolean {
    STATE.get()
        .and_then(|s| s.conn.lock().ok()?.execute(sql, p).ok())
        .is_some() as jboolean
}

fn encrypt(cipher: &Aes256Gcm, text: &str) -> Option<Vec<u8>> {
    let mut nonce = [0u8; 12];
    rand::thread_rng().fill_bytes(&mut nonce);
    let mut out = nonce.to_vec();
    out.extend(cipher.encrypt(Nonce::from_slice(&nonce), text.as_bytes()).ok()?);
    Some(out)
}

fn decrypt(cipher: &Aes256Gcm, blob: &[u8]) -> Option<String> {
    if blob.len() < 12 { return None; }
    let (nonce, data) = blob.split_at(12);
    String::from_utf8(cipher.decrypt(Nonce::from_slice(nonce), data).ok()?).ok()
}

fn load(limit: i64) -> Option<String> {
    let state = STATE.get()?;
    let conn = state.conn.lock().ok()?;
    let mut stmt = conn.prepare(
        "SELECT id, content, kind, pinned, created_at FROM clips ORDER BY pinned DESC, created_at DESC LIMIT ?1",
    ).ok()?;
    let rows = stmt.query_map(params![limit.max(1)], |r| {
        Ok((r.get(0)?, r.get::<_, Vec<u8>>(1)?, r.get(2)?, r.get::<_, i64>(3)? != 0, r.get(4)?))
    }).ok()?;
    let items: Vec<ClipItem> = rows.flatten()
        .filter_map(|(id, blob, kind, pinned, created_at)| {
            Some(ClipItem { id, content: decrypt(&state.cipher, &blob)?, kind, pinned, created_at })
        })
        .collect();
    serde_json::to_string(&items).ok()
}

#[no_mangle]
pub extern "system" fn Java_com_glassclip_RustBridge_init(
    mut env: JNIEnv, _class: JClass, db_path: JString, key_secret: JString,
) -> jboolean {
    let (Some(path), Some(secret)) = (get_string(&mut env, db_path), get_string(&mut env, key_secret))
        else { return JNI_FALSE };
    if STATE.get().is_some() { return 1; }
    let Ok(conn) = Connection::open(path) else { return JNI_FALSE };
    if conn.execute_batch(
        "CREATE TABLE IF NOT EXISTS clips (
            id INTEGER PRIMARY KEY AUTOINCREMENT, content BLOB NOT NULL,
            hash TEXT NOT NULL UNIQUE, kind TEXT NOT NULL DEFAULT 'text',
            pinned INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS idx_clips_sort ON clips(pinned DESC, created_at DESC);",
    ).is_err() { return JNI_FALSE; }
    let key: [u8; 32] = Sha256::digest(secret.as_bytes()).into();
    let _ = STATE.set(AppState { conn: Mutex::new(conn), cipher: Aes256Gcm::new(&key.into()) });
    1
}

#[no_mangle]
pub extern "system" fn Java_com_glassclip_RustBridge_addClip(
    mut env: JNIEnv, _class: JClass, content: JString, kind: JString,
) -> jboolean {
    let Some(state) = STATE.get() else { return JNI_FALSE };
    let Some(text) = get_string(&mut env, content).filter(|t| !t.trim().is_empty()) else { return JNI_FALSE };
    let kind = get_string(&mut env, kind).unwrap_or_else(|| "text".into());
    let hash = format!("{:x}", Sha256::digest(text.as_bytes()));
    let now = SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_millis() as i64;
    let Some(blob) = encrypt(&state.cipher, &text) else { return JNI_FALSE };
    run("INSERT INTO clips (content, hash, kind, pinned, created_at) VALUES (?1, ?2, ?3, 0, ?4)
         ON CONFLICT(hash) DO UPDATE SET created_at = excluded.created_at",
        params![blob, hash, kind, now])
}

#[no_mangle]
pub extern "system" fn Java_com_glassclip_RustBridge_getClipsJson(env: JNIEnv, _class: JClass, limit: jlong) -> jstring {
    let json = load(limit).unwrap_or_else(|| "[]".into());
    env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_glassclip_RustBridge_togglePin(_env: JNIEnv, _class: JClass, id: jlong) -> jboolean {
    run("UPDATE clips SET pinned = 1 - pinned WHERE id = ?1", params![id])
}

#[no_mangle]
pub extern "system" fn Java_com_glassclip_RustBridge_deleteClip(_env: JNIEnv, _class: JClass, id: jlong) -> jboolean {
    run("DELETE FROM clips WHERE id = ?1", params![id])
}

#[no_mangle]
pub extern "system" fn Java_com_glassclip_RustBridge_clearUnpinned(_env: JNIEnv, _class: JClass) -> jboolean {
    run("DELETE FROM clips WHERE pinned = 0", [])
}
