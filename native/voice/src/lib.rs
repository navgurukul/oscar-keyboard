//! JNI bridge for `org.oscar.kb.speechRecognition.TinyAsr`.
//! One [`Recognizer`] is one recording: create, push audio while reading text, finish, read the rest, free.
//! A handle must only be used from one thread at a time.

use jni::objects::{JClass, JFloatArray, JString};
use jni::sys::{jint, jlong, jstring};
use jni::JNIEnv;
use tinyasr::{Models, Transcription, Word, DEFAULT_BEAM};

pub struct Recognizer {
    // Borrows from `models`, so it is always dropped first (see Drop).
    transcription: Option<Transcription<'static>>,
    models: *mut Models,
    text: String,
}

impl Recognizer {
    pub fn new(asr: &str, vad: &str, lang: &str, threads: usize) -> Result<Self, String> {
        let mut models = Models::load_file(asr, vad)?;
        models.set_threads(threads);
        let models = Box::into_raw(Box::new(models));
        // SAFETY: `models` lives on the heap, is never moved or mutated again, and is freed only in Drop, after
        // the transcription that borrows it.
        match Transcription::new(unsafe { &*models }, lang, DEFAULT_BEAM) {
            Ok(t) => Ok(Recognizer { transcription: Some(t), models, text: String::new() }),
            Err(e) => {
                // SAFETY: nothing borrows `models` when creation failed.
                drop(unsafe { Box::from_raw(models) });
                Err(e)
            }
        }
    }

    /// Names and words to expect, one per line. Only the first 64 are used. Call it before the first `text`.
    pub fn set_words(&mut self, lines: &str) {
        if let Some(t) = self.transcription.as_mut() {
            let words: Vec<&str> = lines.lines().collect();
            t.set_context_phrases(&words, 0.0); // 0: tinyasr's own strength
        }
    }

    pub fn push(&mut self, pcm: &[f32]) {
        if let Some(t) = self.transcription.as_mut() {
            t.push(pcm);
        }
    }

    pub fn finish(&mut self) {
        if let Some(t) = self.transcription.as_mut() {
            t.finish();
        }
    }

    /// Decodes every sentence that is ready and returns all the text so far.
    pub fn text(&mut self) -> &str {
        if let Some(t) = self.transcription.as_mut() {
            for words in t.by_ref() {
                append(&mut self.text, &words);
            }
        }
        &self.text
    }
}

impl Drop for Recognizer {
    fn drop(&mut self) {
        self.transcription = None;
        // SAFETY: came from Box::into_raw in `new`; its only borrower was dropped on the line above.
        drop(unsafe { Box::from_raw(self.models) });
    }
}

fn append(text: &mut String, words: &[Word]) {
    for w in words {
        if !w.join && !text.is_empty() {
            text.push(' ');
        }
        text.push_str(&w.text);
    }
}

fn throw(env: &mut JNIEnv, message: String) {
    let _ = env.throw_new("java/lang/IllegalStateException", message);
}

#[no_mangle]
pub extern "system" fn Java_org_oscar_kb_speechRecognition_TinyAsr_nativeCreate(
    mut env: JNIEnv, _: JClass, asr: JString, vad: JString, lang: JString, threads: jint,
) -> jlong {
    let created = (|| {
        let mut string = |s: &JString| env.get_string(s).map(String::from).map_err(|e| e.to_string());
        let (asr, vad, lang) = (string(&asr)?, string(&vad)?, string(&lang)?);
        Recognizer::new(&asr, &vad, &lang, threads.max(1) as usize)
    })();
    match created {
        Ok(r) => Box::into_raw(Box::new(r)) as jlong,
        Err(e) => {
            throw(&mut env, e);
            0
        }
    }
}

/// # Safety
/// `handle` must come from nativeCreate and not have been freed (TinyAsr.kt guarantees it).
#[no_mangle]
pub unsafe extern "system" fn Java_org_oscar_kb_speechRecognition_TinyAsr_nativeSetWords(
    mut env: JNIEnv, _: JClass, handle: jlong, lines: JString,
) {
    match env.get_string(&lines).map(String::from) {
        Ok(s) => (*(handle as *mut Recognizer)).set_words(&s),
        Err(e) => throw(&mut env, e.to_string()),
    }
}

/// # Safety
/// As nativeSetWords.
#[no_mangle]
pub unsafe extern "system" fn Java_org_oscar_kb_speechRecognition_TinyAsr_nativePush(
    mut env: JNIEnv, _: JClass, handle: jlong, pcm: JFloatArray, length: jint,
) {
    let mut samples = vec![0f32; length.max(0) as usize];
    if let Err(e) = env.get_float_array_region(&pcm, 0, &mut samples) {
        return throw(&mut env, e.to_string());
    }
    (*(handle as *mut Recognizer)).push(&samples);
}

/// # Safety
/// As nativePush.
#[no_mangle]
pub unsafe extern "system" fn Java_org_oscar_kb_speechRecognition_TinyAsr_nativeFinish(
    _: JNIEnv, _: JClass, handle: jlong,
) {
    (*(handle as *mut Recognizer)).finish();
}

/// # Safety
/// As nativePush.
#[no_mangle]
pub unsafe extern "system" fn Java_org_oscar_kb_speechRecognition_TinyAsr_nativeText(
    mut env: JNIEnv, _: JClass, handle: jlong,
) -> jstring {
    match env.new_string((*(handle as *mut Recognizer)).text()) {
        Ok(s) => s.into_raw(),
        Err(e) => {
            throw(&mut env, e.to_string());
            std::ptr::null_mut()
        }
    }
}

/// # Safety
/// As nativePush; the handle is invalid afterwards.
#[no_mangle]
pub unsafe extern "system" fn Java_org_oscar_kb_speechRecognition_TinyAsr_nativeFree(
    _: JNIEnv, _: JClass, handle: jlong,
) {
    drop(Box::from_raw(handle as *mut Recognizer));
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn words_are_joined_with_spaces_unless_marked() {
        let w = |t: &str, join| Word { text: t.into(), start: 0.0, end: 0.0, join };
        let mut s = String::new();
        append(&mut s, &[w("Hello", false), w(",", true)]);
        append(&mut s, &[w("world.", false)]);
        assert_eq!(s, "Hello, world.");
    }

    #[test]
    fn missing_files_are_an_error() {
        assert!(Recognizer::new("/nope", "/nope", "en", 1).is_err());
    }
}
