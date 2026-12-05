mod application;
mod domain;
mod ffi;
mod jellyfin;
mod sqlite;

uniffi::setup_scaffolding!();

pub use ffi::*;
