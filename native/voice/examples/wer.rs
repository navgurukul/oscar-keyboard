//! Word error rate through the same Recognizer the keyboard uses, audio fed in 100 ms pieces as the microphone does.
//! Each recording is heard three times: without saved words, with saved words that are not in it, and with its own rare
//! words among those. Saved words have to help, and words that nobody says must not harm.
//! wer <model.tzf> <vad.onnx> <lang> <list.tsv> <max WER %>
//! list.tsv: wav (16 kHz mono s16) TAB reference TAB its own rare words TAB other words, both separated by |
use oscar_voice::Recognizer;

fn words(s: &str) -> Vec<String> {
    let keep = |c: char| c.is_alphanumeric() || matches!(c, '\u{0900}'..='\u{0963}' | '\u{0970}'..='\u{097F}');
    s.to_lowercase().chars().map(|c| if keep(c) { c } else { ' ' }).collect::<String>()
        .split_whitespace().map(String::from).collect()
}

fn distance(a: &[String], b: &[String]) -> usize {
    let mut row: Vec<usize> = (0..=b.len()).collect();
    for i in 1..=a.len() {
        let mut diagonal = row[0];
        row[0] = i;
        for j in 1..=b.len() {
            let above = row[j];
            row[j] = (above + 1).min(row[j - 1] + 1).min(diagonal + (a[i - 1] != b[j - 1]) as usize);
            diagonal = above;
        }
    }
    row[b.len()]
}

#[derive(Default)]
struct Score { errors: usize, total: usize, rare: usize, rare_total: usize, time: f64 }

impl Score {
    fn wer(&self) -> f64 { 100.0 * self.errors as f64 / self.total as f64 }
    fn rare_right(&self) -> f64 { 100.0 * self.rare as f64 / self.rare_total as f64 }
}

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let names = ["no saved words", "other words saved", "its own words saved too"];
    let mut scores: [Score; 3] = Default::default();
    let mut seconds = 0.0;
    for line in std::fs::read_to_string(&a[4]).unwrap().lines() {
        let f: Vec<&str> = line.split('\t').collect();
        let bytes = std::fs::read(f[0]).unwrap();
        let data = bytes.windows(4).position(|w| w == b"data").unwrap() + 8;
        let pcm: Vec<f32> = bytes[data..].chunks_exact(2).map(|b| i16::from_le_bytes([b[0], b[1]]) as f32 / 32768.0).collect();
        seconds += pcm.len() as f64 / 16000.0;
        let split = |s: &str| s.split('|').filter(|w| !w.is_empty()).map(String::from).collect::<Vec<_>>();
        let (own, other) = (split(f[2]), split(f[3]));
        let mut both = other.clone();
        both.splice(other.len() / 2..other.len() / 2, own.clone()); // not first, where they would always be read
        let reference = words(f[1]);
        println!("ref {}", f[1]);
        for (i, saved) in [vec![], other, both].iter().enumerate() {
            let start = std::time::Instant::now();
            let mut r = Recognizer::new(&a[1], &a[2], &a[3], 2).unwrap();
            if !saved.is_empty() {
                r.set_words(&saved.join("\n"));
            }
            for piece in pcm.chunks(1600) {
                r.push(piece);
                r.text();
            }
            r.finish();
            let text = r.text().to_string();
            let heard = words(&text);
            let errors = distance(&reference, &heard);
            println!("  [{errors}/{}] {text}", reference.len());
            let s = &mut scores[i];
            s.time += start.elapsed().as_secs_f64();
            s.errors += errors;
            s.total += reference.len();
            s.rare_total += own.len();
            s.rare += own.iter().filter(|w| words(w).iter().all(|w| heard.contains(w))).count();
        }
    }
    for (s, name) in scores.iter().zip(names) {
        println!("RESULT {}, {name}: WER {:.1}% ({}/{} words), rare words right {:.0}% ({}/{}), {:.1}x realtime",
            a[3], s.wer(), s.errors, s.total, s.rare_right(), s.rare, s.rare_total, seconds / s.time);
    }
    let [none, other, own] = scores;
    assert!(none.wer() <= a[5].parse().unwrap(), "word error rate is above {}%", a[5]);
    assert!(other.wer() <= none.wer() + 1.0, "saved words that nobody says do harm");
    let misheard = none.rare_total - none.rare;
    assert!((own.rare as f64) >= none.rare as f64 + 0.2 * misheard as f64, "saved words fix less than a fifth of the misheard ones");
}
