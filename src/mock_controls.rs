//! Stand-in for souvlaki on Android, where Kotlin owns the media session.
use std::{convert::Infallible, time::Duration};

#[allow(unused)]
pub struct PlatformConfig<'a> {
    pub dbus_name: &'a str,
    pub display_name: &'a str,
    pub hwnd: Option<*mut std::ffi::c_void>,
}
#[allow(unused)]
pub struct MediaMetadata<'a> {
    pub title: Option<&'a str>,
    pub album: Option<&'a str>,
    pub artist: Option<&'a str>,
    pub duration: Option<Duration>,
    pub cover_url: Option<&'a str>,
}
#[allow(unused)]
pub struct MediaPosition(pub Duration);
#[allow(unused)]
pub enum MediaPlayback {
    Playing { progress: Option<MediaPosition> },
    Paused { progress: Option<MediaPosition> },
}
#[allow(unused)]
pub enum MediaControlEvent { Play, Pause, Toggle, Next, Previous, SetPosition(MediaPosition), DummyEvent }

pub struct MediaControls;
impl MediaControls {
    pub fn new(_: PlatformConfig) -> Result<Self, Infallible> { Ok(Self) }
    pub fn attach<F: Fn(MediaControlEvent) + Send + 'static>(&mut self, _: F) -> Result<(), Infallible> { Ok(()) }
    pub fn set_metadata(&mut self, _: MediaMetadata) -> Result<(), Infallible> { Ok(()) }
    pub fn set_playback(&mut self, _: MediaPlayback) -> Result<(), Infallible> { Ok(()) }
}
