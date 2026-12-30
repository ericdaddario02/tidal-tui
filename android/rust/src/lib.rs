use std::{sync::{Arc, Mutex}, thread, time::Duration};
use tidal_tui::{player::Player, rtidalapi::{session::LOGIN_HOOK, Session, Track, User}, AppEvent};

uniffi::setup_scaffolding!();

#[derive(Debug, uniffi::Error)]
#[uniffi(flat_error)]
pub enum TidalError { Failed(String) }
impl std::fmt::Display for TidalError {
    fn fmt(&self, f: &mut std::fmt::Formatter) -> std::fmt::Result {
        let Self::Failed(m) = self;
        f.write_str(m)
    }
}
fn fail(e: impl std::fmt::Display) -> TidalError { TidalError::Failed(e.to_string()) }

#[derive(Clone, Default, uniffi::Record)]
pub struct Snapshot {
    pub title: Option<String>,
    pub artist: String,
    pub duration_ms: u64,
    pub position_ms: u64,
    pub playing: bool,
    pub cover_url: String,
}

#[uniffi::export(with_foreign)]
pub trait Listener: Send + Sync {
    fn login_url(&self, url: String);
    fn changed(&self);
}

fn snapshot_player(p: &Player) -> Snapshot {
    let mut s = Snapshot { playing: p.is_playing(), position_ms: p.get_position().as_millis() as u64, ..Default::default() };
    if let Some(t) = p.get_current_track() {
        s.title = t.get_attribtues().ok().map(|a| a.title.clone());
        s.artist = t.get_artist().map(|a| a.attributes.name.clone()).unwrap_or_default();
        s.duration_ms = t.get_duration().map(|d| d.as_millis() as u64).unwrap_or(0);
        s.cover_url = t.get_album().map(|a| a.cover_art_url.clone()).unwrap_or_default();
    }
    s
}

#[derive(uniffi::Object)]
pub struct Engine {
    session: Arc<Session>,
    player: Arc<Mutex<Player>>,
    // Cached so Android's main thread never waits on the player lock.
    snapshot: Arc<Mutex<Snapshot>>,
}

impl Engine {
    fn with_unlocked_player(&self, f: impl FnOnce(&mut Player) -> Result<(), Box<dyn std::error::Error>>) -> Result<(), TidalError> {
        let mut p = self.player.lock().map_err(fail)?;
        let result = f(&mut p).map_err(fail);
        *self.snapshot.lock().unwrap() = snapshot_player(&p);
        result
    }
}

#[uniffi::export]
impl Engine {
    #[uniffi::constructor]
    pub fn new(dir: String, listener: Arc<dyn Listener>) -> Result<Arc<Self>, TidalError> {
        let l = listener.clone();
        let _ = LOGIN_HOOK.set(Box::new(move |url| l.login_url(url)));
        let session = Arc::new(Session::new("", "", "CA", &dir).map_err(fail)?);
        let player = Arc::new(Mutex::new(Player::new().map_err(fail)?));
        let (tx, mut rx) = tokio::sync::mpsc::channel::<AppEvent>(2);
        Player::start_polling_thread(player.clone(), tx).map_err(fail)?;
        let snapshot = Arc::new(Mutex::new(Snapshot::default()));
        let (p, s) = (player.clone(), snapshot.clone());
        thread::spawn(move || {
            while rx.blocking_recv().is_some() {
                // Let the polling thread finish updating before reading.
                thread::sleep(Duration::from_millis(60));
                let new = snapshot_player(&p.lock().unwrap());
                *s.lock().unwrap() = new;
                listener.changed();
            }
        });
        Ok(Arc::new(Self { session, player, snapshot }))
    }

    pub fn snapshot(&self) -> Snapshot { self.snapshot.lock().unwrap().clone() }

    pub fn play_track(&self, id: String) -> Result<(), TidalError> {
        let track = Arc::new(Track::new(self.session.clone(), id).map_err(fail)?);
        self.with_unlocked_player(|p| { p.set_queue(vec![track]); p.play() })
    }

    fn shuffle_all(&self) -> Result<(), TidalError> {
        let user = User::get_current_user(Arc::clone(&self.session))
            .map_err(fail)?;
        let collection_tracks = user.get_collection_tracks()
            .cloned()
            .map_err(fail)?
            .into_iter()
            .map(|t| Arc::new(t))
            .collect();
        self.with_unlocked_player(|p| {
            p.set_queue(collection_tracks);
            p.shuffle_queue();
            p.play()
        })
    }

    pub fn play(&self) -> Result<(), TidalError> { self.with_unlocked_player(|p| p.play()) }
    pub fn pause(&self) -> Result<(), TidalError> { self.with_unlocked_player(|p| p.pause()) }
    pub fn next(&self) -> Result<(), TidalError> { self.with_unlocked_player(|p| p.next()) }
    pub fn prev(&self) -> Result<(), TidalError> { self.with_unlocked_player(|p| p.prev()) }
    pub fn seek(&self, ms: u64) -> Result<(), TidalError> { self.with_unlocked_player(|p| p.set_position(Duration::from_millis(ms))) }
}

/// Gives cpal access to the Android context.
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_tidal_Native_init(env: jni::JNIEnv, _: jni::objects::JObject, ctx: jni::objects::JObject) {
    static ONCE: std::sync::Once = std::sync::Once::new();
    ONCE.call_once(|| {
        let vm = env.get_java_vm().unwrap();
        let global = env.new_global_ref(ctx).unwrap();
        unsafe { ndk_context::initialize_android_context(vm.get_java_vm_pointer().cast(), global.as_obj().as_raw().cast()) };
        std::mem::forget(global);
    });
}
