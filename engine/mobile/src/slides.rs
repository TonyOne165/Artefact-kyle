//! PowerPoint presentations (.pptx) through storytold/deckcraft's reader and slide renderer: each
//! slide is a page of the viewer (see [`crate::office`]). Editing changes DeckCraft's model and
//! saves through its writer; neither needs the deckcraft engine.

use std::sync::{Arc, Mutex, MutexGuard, PoisonError};

use deckcraft_model::defaults::{layout_of_kind, new_slide};
use deckcraft_model::resolve::{self, Ctx};
use deckcraft_model::style::PictureFill;
use deckcraft_model::text::{Action, Align, Bullet};
use deckcraft_model::{
    Background, ColorRef, Fill, Geom, LayoutType, Line, Paragraph, Presentation, Rgba, Run, SchemeSlot, Shape, ShapeKind, TextBody, Theme, Xfrm,
};
use deckcraft_render::RenderOpts;
use pdfcraft_render::PageText;
use serde_json::{Value, json};

use crate::office::{OfficeDoc, is_web_link, text_glyph};
use crate::{DocumentInfo, DocumentKind, LinkInfo, MobileError, PageInfo, RenderedImage, TileRect};

/// The most steps Undo keeps.
const MAX_UNDO: usize = 50;

/// The presentation as it is, and its history (each step shares what it didn't change).
struct DeckState {
    pres: Arc<Presentation>,
    saved: Arc<Presentation>,
    undo: Vec<Arc<Presentation>>,
    redo: Vec<Arc<Presentation>>,
    /// Bumped by every change: the app's page caches key on it.
    generation: u64,
}

/// One open presentation and its slides' text layers.
pub(crate) struct SlideDeck {
    state: Mutex<DeckState>,
    /// A PowerPoint 97-2003 file: only its text was read, so it is not written back.
    legacy: bool,
    name: String,
    path: String,
    file_size: u64,
    /// Opened with a password.
    encrypted: bool,
    texts: Mutex<(u64, Vec<Option<Arc<PageText>>>)>,
}

/// Worker threads a slide renders on (effects that blur need some).
const THREADS: u16 = 2;

/// Gives the slides' font database the faces Artefact bundles (the Word engine's: Source Sans 3,
/// Source Serif 4, Inter, JetBrains Mono), once. A phone has no Calibri, Arial or Times New Roman,
/// nor the desktop stand-ins DeckCraft looks for, so without these every run of text fell through
/// to its last-resort face and a deck's fonts all looked replaced; with them each family gets a
/// stand-in of its own kind (see `substitutes` in vendor/deckcraft-fonts).
pub(crate) fn ensure_fonts() {
    static ONCE: std::sync::Once = std::sync::Once::new();
    ONCE.call_once(|| {
        let db = deckcraft_fonts::FontDb::global();
        for bytes in wordcraft_fonts::bundled() {
            db.add_font(bytes.to_vec());
        }
    });
}

impl SlideDeck {
    /// A password-protected presentation is an ordinary package inside an encrypted compound file
    /// ([MS-OFFCRYPTO], the same wrapping Word and Excel use): it is decrypted with `password`
    /// (Agile and Standard encryption), then read like any other.
    pub(crate) fn open(path: &str, bytes: &[u8], password: Option<&str>) -> Result<SlideDeck, MobileError> {
        if deckcraft_pptx::is_encrypted(bytes) {
            use gridcraft_xlsx::DecryptError;
            // a scheme no password opens (RC4, rights management) is said at once, before asking
            if let Err(e @ DecryptError::Unsupported(_)) = gridcraft_xlsx::check_encryption(bytes) {
                return Err(MobileError::Open(format!("this presentation can't be opened: {e}")));
            }
            let Some(password) = password else { return Err(MobileError::NeedsPassword) };
            let package = gridcraft_xlsx::decrypt(bytes, password).map_err(|e| match e {
                DecryptError::WrongPassword => MobileError::WrongPassword,
                other => MobileError::Open(format!("this presentation can't be opened: {other}")),
            })?;
            let pres = deckcraft_pptx::import(&package).map_err(|e| MobileError::Open(e.to_string()))?;
            let mut deck = Self::of(path, pres, bytes.len());
            deck.encrypted = true;
            return Ok(deck);
        }
        let pres = deckcraft_pptx::import(bytes).map_err(|e| MobileError::Open(e.to_string()))?;
        Ok(Self::of(path, pres, bytes.len()))
    }

    /// A PowerPoint 97-2003 presentation (.ppt): its slides' text in a deck of its size.
    pub(crate) fn open_ppt(path: &str, bytes: &[u8]) -> Result<SlideDeck, MobileError> {
        let pres = crate::ppt::import(bytes).map_err(MobileError::Open)?;
        let mut deck = Self::of(path, pres, bytes.len());
        deck.legacy = true;
        Ok(deck)
    }

    fn of(path: &str, pres: Presentation, size: usize) -> SlideDeck {
        ensure_fonts();
        let pres = Arc::new(pres);
        SlideDeck {
            state: Mutex::new(DeckState { saved: pres.clone(), pres, undo: Vec::new(), redo: Vec::new(), generation: 0 }),
            legacy: false,
            name: crate::office::file_name(path),
            path: path.to_string(),
            file_size: size as u64,
            encrypted: false,
            texts: Mutex::new((0, Vec::new())),
        }
    }

    fn lock(&self) -> MutexGuard<'_, DeckState> {
        self.state.lock().unwrap_or_else(PoisonError::into_inner)
    }

    /// The presentation as it is now (shared: reading it never holds the lock).
    fn pres(&self) -> Arc<Presentation> {
        self.lock().pres.clone()
    }

    /// Why the presentation can't be changed and saved, if it can't.
    fn read_only(&self) -> Option<&'static str> {
        if self.legacy {
            Some("PowerPoint 97-2003 presentations open for viewing only")
        } else if self.encrypted {
            Some("Password-protected presentations open for viewing only")
        } else {
            None
        }
    }

    /// What can be picked on slide `page` while editing: its own top-level shapes, back to front.
    pub(crate) fn boxes(&self, page: u32) -> Result<Vec<SlideBox>, MobileError> {
        let pres = self.pres();
        let i = slide_at(&pres, page)?;
        let Some(slide) = pres.slides.get(i) else { return Ok(Vec::new()) };
        let Some(ctx) = Ctx::for_slide(&pres, slide) else { return Ok(Vec::new()) };
        Ok(deckcraft_render::place_slide(&pres, i)
            .shapes
            .iter()
            .filter(|p| p.parent.is_none())
            .filter_map(|p| {
                let shape = slide.shape(p.id)?;
                let editable = matches!(shape.kind, ShapeKind::Shape);
                let body = shape.text.clone().unwrap_or_default();
                let para = body.paragraphs.first().cloned().unwrap_or_default();
                let first = para.runs.first().map_or_else(|| para.end_props.clone(), |r| r.props.clone());
                let run = resolve::run(&ctx, shape, &para, &first);
                let color = resolve::text_color(&ctx, &run);
                let align = match resolve::para(&ctx, shape, &para).align {
                    Some(Align::Center) => "c",
                    Some(Align::Right) => "r",
                    _ => "l",
                };
                let placeholder = match shape.ph_type() {
                    Some(t) if t.is_title() => "title",
                    Some(_) => "body",
                    None => "",
                };
                let r = p.rect;
                Some(SlideBox {
                    id: shape.id.0,
                    x0: r.x0 as f32,
                    y0: r.y0 as f32,
                    x1: r.x1 as f32,
                    y1: r.y1 as f32,
                    text: body.text(),
                    editable,
                    placeholder: placeholder.into(),
                    size: run.size.unwrap_or(18.0) as f32,
                    bold: run.bold.unwrap_or(false),
                    italic: run.italic.unwrap_or(false),
                    underline: run.underline.as_deref().is_some_and(|u| u != "none"),
                    color: (u32::from(color.r) << 16) | (u32::from(color.g) << 8) | u32::from(color.b),
                    align: align.into(),
                })
            })
            .collect())
    }

    /// Change the presentation: `text.set {slide, shape, text}`, `format {slide, shape, bold?,
    /// italic?, underline?, size?, color?, align?}`, `shape.add {slide}`, `shape.delete {slide,
    /// shape}`, `shape.move {slide, shape, dx, dy, dw, dh}`, `slide.add {after, layout}`,
    /// `slide.duplicate {slide}`, `slide.delete {slide}`, `slide.move {slide, to}`, `undo`, `redo`.
    pub(crate) fn command(&self, command: &str, params: &Value) -> Result<Value, MobileError> {
        if let Some(why) = self.read_only() {
            return Err(MobileError::Command(why.into()));
        }
        let mut state = self.lock();
        let s = &mut *state;
        match command {
            "undo" | "redo" => {
                let (from, to) = if command == "undo" { (&mut s.undo, &mut s.redo) } else { (&mut s.redo, &mut s.undo) };
                if let Some(previous) = from.pop() {
                    to.push(std::mem::replace(&mut s.pres, previous));
                    s.generation = s.generation.wrapping_add(1);
                }
                Ok(Value::Null)
            }
            _ => {
                let mut next = (*s.pres).clone();
                let out = apply(&mut next, command, params)?;
                s.undo.push(std::mem::replace(&mut s.pres, Arc::new(next)));
                if s.undo.len() > MAX_UNDO {
                    s.undo.remove(0);
                }
                s.redo.clear();
                s.generation = s.generation.wrapping_add(1);
                Ok(out)
            }
        }
    }
}

/// A shape of a slide as the editor shows it. The box is in slide points, colours `0xRRGGBB`.
#[derive(Debug, Clone, uniffi::Record)]
pub struct SlideBox {
    pub id: u32,
    pub x0: f32,
    pub y0: f32,
    pub x1: f32,
    pub y1: f32,
    pub text: String,
    /// Text can be typed in it (not a picture, table, chart or group).
    pub editable: bool,
    /// `title`, `body`, or empty for a shape that is no placeholder.
    pub placeholder: String,
    pub size: f32,
    pub bold: bool,
    pub italic: bool,
    pub underline: bool,
    pub color: u32,
    /// `l`, `c` or `r`.
    pub align: String,
}

/// Write a new presentation, one empty title slide, to absolute path `path`.
pub(crate) fn create(path: &str) -> Result<(), MobileError> {
    ensure_fonts();
    let pres = deckcraft_model::defaults::new_presentation(None);
    let bytes = deckcraft_pptx::export(&pres).map_err(|e| MobileError::Command(e.to_string()))?;
    std::fs::write(path, bytes).map_err(|e| MobileError::Command(format!("{path}: {e}")))
}

fn slide_at(pres: &Presentation, page: u32) -> Result<usize, MobileError> {
    let n = pres.slides.len();
    let i = page as usize;
    if i < n { Ok(i) } else { Err(MobileError::Render(format!("slide {} is out of range: the presentation has {n} slides", u64::from(page) + 1))) }
}

fn refused(what: &str) -> MobileError {
    MobileError::Command(what.into())
}

fn number(params: &Value, key: &str) -> Option<f64> {
    params.get(key).and_then(Value::as_f64).filter(|n| n.is_finite())
}

fn index(params: &Value, key: &str) -> Result<u32, MobileError> {
    params.get(key).and_then(Value::as_u64).and_then(|n| u32::try_from(n).ok()).ok_or_else(|| refused(&format!("missing `{key}`")))
}

fn apply(pres: &mut Presentation, command: &str, params: &Value) -> Result<Value, MobileError> {
    match command {
        "slide.add" => {
            let after = slide_at(pres, index(params, "after")?)?;
            let kind = match params.get("layout").and_then(Value::as_str) {
                Some("title") => LayoutType::Title,
                Some("titleOnly") => LayoutType::TitleOnly,
                Some("blank") => LayoutType::Blank,
                Some("section") => LayoutType::SectionHeader,
                Some("two") => LayoutType::TwoContent,
                Some("comparison") => LayoutType::Comparison,
                _ => LayoutType::TitleAndContent,
            };
            let current = pres.slides.get(after).map(|s| s.layout);
            let layout = layout_of_kind(pres, kind).or(current).ok_or_else(|| refused("no layout"))?;
            let slide = new_slide(pres, layout).ok_or_else(|| refused("the presentation can't grow"))?;
            pres.slides.insert(after + 1, Arc::new(slide));
            Ok(json!({ "slide": after + 1 }))
        }
        "slide.duplicate" => {
            let i = slide_at(pres, index(params, "slide")?)?;
            let mut copy = pres.slides.get(i).map(|s| (**s).clone()).ok_or_else(|| refused("no slide"))?;
            copy.id.0 = pres.alloc_id().ok_or_else(|| refused("the presentation can't grow"))?;
            // animations name the original's shapes
            copy.animations.clear();
            pres.slides.insert(i + 1, Arc::new(copy));
            Ok(json!({ "slide": i + 1 }))
        }
        "slide.delete" => {
            let i = slide_at(pres, index(params, "slide")?)?;
            if pres.slides.len() <= 1 {
                return Err(refused("a presentation keeps at least one slide"));
            }
            pres.slides.remove(i);
            Ok(json!({ "slide": i.min(pres.slides.len() - 1) }))
        }
        "slide.move" => {
            let i = slide_at(pres, index(params, "slide")?)?;
            let to = slide_at(pres, index(params, "to")?)?;
            let slide = pres.slides.remove(i);
            pres.slides.insert(to, slide);
            Ok(json!({ "slide": to }))
        }
        "shape.add" => {
            let i = slide_at(pres, index(params, "slide")?)?;
            let id = pres.alloc_id().ok_or_else(|| refused("the presentation can't grow"))?;
            let (w, h) = (pres.slide_size.width, pres.slide_size.height);
            let mut shape = Shape {
                kind: ShapeKind::Shape,
                text: Some(TextBody { paragraphs: vec![Paragraph::default()], ..Default::default() }),
                ..Default::default()
            };
            match params.get("geometry").and_then(Value::as_str) {
                Some(preset) => {
                    shape.name = format!("Shape {id}");
                    shape.geom = Geom::preset(preset);
                    shape.fill = Some(Fill::solid(ColorRef::scheme(SchemeSlot::Accent1)));
                    shape.xfrm = Some(Xfrm::new(w * 0.375, h * 0.35, w * 0.25, h * 0.3));
                }
                None => {
                    shape.name = format!("TextBox {id}");
                    shape.geom = Geom::preset("rect");
                    shape.text_box = true;
                    shape.xfrm = Some(Xfrm::new(w * 0.2, h * 0.4, w * 0.6, 48.0));
                }
            }
            shape.id.0 = id;
            push_shape(pres, i, shape)?;
            Ok(json!({ "shape": id }))
        }
        "picture.add" => {
            let i = slide_at(pres, index(params, "slide")?)?;
            let path = params.get("path").and_then(Value::as_str).ok_or_else(|| refused("missing `path`"))?;
            let mime = params.get("mime").and_then(Value::as_str).unwrap_or("image/jpeg");
            let data = std::fs::read(path).map_err(|e| MobileError::Command(format!("{path}: {e}")))?;
            let (pw, ph) = (number(params, "width").unwrap_or(4.0).max(1.0), number(params, "height").unwrap_or(3.0).max(1.0));
            let ext = if mime == "image/png" { "png" } else { "jpeg" };
            let media = pres.add_media(&format!("image.{ext}"), mime, data).ok_or_else(|| refused("the presentation can't grow"))?;
            let id = pres.alloc_id().ok_or_else(|| refused("the presentation can't grow"))?;
            let (w, h) = (pres.slide_size.width, pres.slide_size.height);
            // a width asked for (a signature), else as large as fits in 60 % of the slide
            let scale = number(params, "boxWidth").map_or_else(|| (w * 0.6 / pw).min(h * 0.6 / ph), |bw| (bw.max(8.0) / pw).min(h * 0.6 / ph));
            let (cx, cy) = (number(params, "x").unwrap_or(w / 2.0), number(params, "y").unwrap_or(h / 2.0));
            let mut shape = Shape {
                name: format!("Picture {id}"),
                kind: ShapeKind::Picture { fill: PictureFill { media, ..Default::default() } },
                geom: Geom::preset("rect"),
                xfrm: Some(Xfrm::new(cx - pw * scale / 2.0, cy - ph * scale / 2.0, pw * scale, ph * scale)),
                ..Default::default()
            };
            shape.id.0 = id;
            push_shape(pres, i, shape)?;
            Ok(json!({ "shape": id }))
        }
        "shape.style" | "shape.order" | "shape.duplicate" | "shape.rotate" => {
            let i = slide_at(pres, index(params, "slide")?)?;
            let id = index(params, "shape")?;
            let new_id = if command == "shape.duplicate" { pres.alloc_id().ok_or_else(|| refused("the presentation can't grow"))? } else { 0 };
            let placed = pres.slides.get(i).and_then(|slide| {
                let ctx = Ctx::for_slide(pres, slide)?;
                slide.shapes.iter().find(|s| s.id.0 == id).map(|s| resolve::xfrm(&ctx, s))
            });
            let slide = Arc::make_mut(pres.slides.get_mut(i).ok_or_else(|| refused("no slide"))?);
            let at = slide.shapes.iter().position(|s| s.id.0 == id).ok_or_else(|| refused("no such shape"))?;
            if command == "shape.order" {
                let shape = slide.shapes.remove(at);
                if params.get("front").and_then(Value::as_bool).unwrap_or(true) {
                    slide.shapes.push(shape);
                } else {
                    slide.shapes.insert(0, shape);
                }
                return Ok(Value::Null);
            }
            if command == "shape.duplicate" {
                let mut copy = slide.shapes.get(at).cloned().ok_or_else(|| refused("no such shape"))?;
                copy.id.0 = new_id;
                // a copy of a placeholder is a box of its own
                copy.ph = None;
                if let Some(mut x) = placed {
                    x.x += 18.0;
                    x.y += 18.0;
                    copy.xfrm = Some(x);
                }
                slide.shapes.push(copy);
                return Ok(json!({ "shape": new_id }));
            }
            let shape = slide.shapes.get_mut(at).ok_or_else(|| refused("no such shape"))?;
            if command == "shape.rotate" {
                let mut x = placed.ok_or_else(|| refused("the shape has no place"))?;
                x.rot = (x.rot + number(params, "by").unwrap_or(15.0)).rem_euclid(360.0);
                shape.xfrm = Some(x);
                return Ok(Value::Null);
            }
            if let Some(fill) = params.get("fill").and_then(Value::as_str) {
                shape.fill = Some(fill_of(fill)?);
            }
            if let Some(line) = params.get("line").and_then(Value::as_str) {
                shape.line = Some(match fill_of(line)? {
                    Fill::Solid { color } => Line::solid(color, 2.25),
                    other => Line { fill: Some(other), ..Default::default() },
                });
            }
            Ok(Value::Null)
        }
        "background" => {
            let i = slide_at(pres, index(params, "slide")?)?;
            let color = params.get("color").and_then(Value::as_str).ok_or_else(|| refused("missing `color`"))?;
            let background = if color == "none" { None } else { Some(Background::Fill { fill: fill_of(color)? }) };
            let all = params.get("all").and_then(Value::as_bool).unwrap_or(false);
            for (k, slide) in pres.slides.iter_mut().enumerate() {
                if all || k == i {
                    Arc::make_mut(slide).background = background.clone();
                }
            }
            Ok(Value::Null)
        }
        "design" => {
            let name = params.get("name").and_then(Value::as_str).ok_or_else(|| refused("missing `name`"))?;
            apply_design(pres, name)?;
            Ok(Value::Null)
        }
        "text.set" | "format" | "shape.delete" | "shape.move" => {
            let i = slide_at(pres, index(params, "slide")?)?;
            let id = index(params, "shape")?;
            // the box as laid out now, for a placeholder that inherits its own
            let placed = pres.slides.get(i).and_then(|slide| {
                let ctx = Ctx::for_slide(pres, slide)?;
                slide.shapes.iter().find(|s| s.id.0 == id).map(|s| resolve::xfrm(&ctx, s))
            });
            let slide = Arc::make_mut(pres.slides.get_mut(i).ok_or_else(|| refused("no slide"))?);
            let at = slide.shapes.iter().position(|s| s.id.0 == id).ok_or_else(|| refused("no such shape"))?;
            if command == "shape.delete" {
                slide.shapes.remove(at);
                slide.animations.clear();
                return Ok(Value::Null);
            }
            let shape = slide.shapes.get_mut(at).ok_or_else(|| refused("no such shape"))?;
            if command == "shape.move" {
                let mut x = placed.ok_or_else(|| refused("the shape has no place"))?;
                x.x += number(params, "dx").unwrap_or(0.0);
                x.y += number(params, "dy").unwrap_or(0.0);
                x.w = (x.w + number(params, "dw").unwrap_or(0.0)).max(12.0);
                x.h = (x.h + number(params, "dh").unwrap_or(0.0)).max(12.0);
                shape.xfrm = Some(x);
                return Ok(Value::Null);
            }
            if !matches!(shape.kind, ShapeKind::Shape) {
                return Err(refused("this shape takes no text"));
            }
            let body = shape.text.get_or_insert_with(TextBody::default);
            if command == "text.set" {
                let text = params.get("text").and_then(Value::as_str).ok_or_else(|| refused("missing `text`"))?;
                set_text(body, text);
            } else {
                format_text(body, params)?;
            }
            Ok(Value::Null)
        }
        _ => Err(refused(&format!("unknown command `{command}`"))),
    }
}

fn push_shape(pres: &mut Presentation, slide: usize, shape: Shape) -> Result<(), MobileError> {
    let slide = pres.slides.get_mut(slide).ok_or_else(|| refused("no slide"))?;
    Arc::make_mut(slide).shapes.push(shape);
    Ok(())
}

fn colour(hex: &str) -> Result<Rgba, MobileError> {
    Rgba::from_hex(hex).ok_or_else(|| refused("not a colour"))
}

/// `none`, or a solid fill of colour `value`.
fn fill_of(value: &str) -> Result<Fill, MobileError> {
    if value == "none" { Ok(Fill::None) } else { Ok(Fill::solid(ColorRef::rgb(colour(value)?))) }
}

/// The name of the coloured band a design draws on every slide.
const BAND: &str = "Artefact band";

/// Artefact's designs: background, text, two accents, the faces, and where the band goes (as
/// fractions of the slide).
fn apply_design(pres: &mut Presentation, name: &str) -> Result<(), MobileError> {
    let (background, text, accent, second, heading, body, band): (&str, &str, &str, &str, &str, &str, Option<[f64; 4]>) = match name {
        "light" => ("FFFFFF", "1F1F1F", "2E6FD8", "F26B1D", "Inter", "Inter", None),
        "night" => ("14182B", "F5F6FA", "5B8DEF", "F2C14E", "Inter", "Inter", Some([0.0, 0.0, 1.0, 0.025])),
        "ocean" => ("EAF4F8", "0B1F2A", "1B7FA6", "36B3A8", "Source Sans 3", "Source Sans 3", Some([0.0, 0.93, 1.0, 0.07])),
        "coral" => ("FFF8F1", "33211B", "E8604C", "F59F00", "Source Serif 4", "Source Sans 3", Some([0.0, 0.0, 0.025, 1.0])),
        "forest" => ("17352B", "F1F5EC", "C9A227", "6FBF8E", "Source Serif 4", "Source Sans 3", Some([0.0, 0.955, 1.0, 0.045])),
        "classic" => ("FFFFFF", "111111", "7A1F2B", "B08D57", "Source Serif 4", "Source Serif 4", Some([0.0, 0.91, 1.0, 0.09])),
        _ => return Err(refused(&format!("unknown design `{name}`"))),
    };
    let (w, h) = (pres.slide_size.width, pres.slide_size.height);
    let mut band_shape = None;
    if let Some([x, y, bw, bh]) = band {
        let mut shape = Shape {
            name: BAND.into(),
            kind: ShapeKind::Shape,
            geom: Geom::preset("rect"),
            fill: Some(Fill::solid(ColorRef::scheme(SchemeSlot::Accent1))),
            line: Some(Line { fill: Some(Fill::None), ..Default::default() }),
            xfrm: Some(Xfrm::new(w * x, h * y, w * bw, h * bh)),
            ..Default::default()
        };
        shape.id.0 = pres.alloc_id().ok_or_else(|| refused("the presentation can't grow"))?;
        band_shape = Some(shape);
    }
    let (background, text, accent, second) = (colour(background)?, colour(text)?, colour(accent)?, colour(second)?);
    for master in &mut pres.masters {
        let master = Arc::make_mut(master);
        let mut theme: Theme = master.theme.clone();
        theme.name = name.into();
        // dk1, lt1, dk2, lt2, accent1, accent2: text and background, then the accents
        for (slot, c) in theme.colors.colors.iter_mut().zip([text, background, text, background, accent, second]) {
            *slot = c;
        }
        theme.fonts.major.latin = heading.into();
        theme.fonts.minor.latin = body.into();
        master.theme = theme;
        master.shapes.retain(|s| s.name != BAND);
        if let Some(shape) = band_shape.clone() {
            master.shapes.insert(0, shape);
        }
    }
    Ok(())
}

/// `text` in place of the body's: each line a paragraph, in the looks of the one it replaces.
fn set_text(body: &mut TextBody, text: &str) {
    let old = std::mem::take(&mut body.paragraphs);
    body.paragraphs = text
        .split('\n')
        .enumerate()
        .map(|(i, line)| {
            let mut para = old.get(i).or(old.last()).cloned().unwrap_or_default();
            let props = para.runs.first().map_or_else(|| para.end_props.clone(), |r| r.props.clone());
            para.runs = if line.is_empty() { Vec::new() } else { vec![Run::with(line, props)] };
            para
        })
        .collect();
}

/// The character and paragraph formats in `params`, on all of the body.
fn format_text(body: &mut TextBody, params: &Value) -> Result<(), MobileError> {
    if body.paragraphs.is_empty() {
        body.paragraphs.push(Paragraph::default());
    }
    let bold = params.get("bold").and_then(Value::as_bool);
    let italic = params.get("italic").and_then(Value::as_bool);
    let underline = params.get("underline").and_then(Value::as_bool);
    let size = number(params, "size").map(|n| n.clamp(1.0, 4000.0));
    let color = match params.get("color").and_then(Value::as_str) {
        Some(hex) => Some(Rgba::from_hex(hex).ok_or_else(|| refused("not a colour"))?),
        None => None,
    };
    deckcraft_model::edit::format_all(body, &|r| {
        if let Some(on) = bold {
            r.bold = Some(on);
        }
        if let Some(on) = italic {
            r.italic = Some(on);
        }
        if let Some(on) = underline {
            r.underline = Some(if on { "sng" } else { "none" }.into());
        }
        if let Some(points) = size {
            r.size = Some(points);
        }
        if let Some(c) = color {
            r.fill = Some(Fill::solid(ColorRef::rgb(c)));
        }
    });
    if let Some(font) = params.get("font").and_then(Value::as_str) {
        deckcraft_model::edit::format_all(body, &|r| r.font = Some(font.into()));
    }
    if let Some(on) = params.get("bullets").and_then(Value::as_bool) {
        for para in &mut body.paragraphs {
            para.props.bullet = Some(if on { Bullet::Char { char: "\u{2022}".into() } } else { Bullet::None });
            para.props.margin_left = Some(if on { 22.0 } else { 0.0 });
            para.props.indent = Some(if on { -22.0 } else { 0.0 });
        }
    }
    let align = match params.get("align").and_then(Value::as_str) {
        Some("l") => Some(Align::Left),
        Some("c") => Some(Align::Center),
        Some("r") => Some(Align::Right),
        _ => None,
    };
    if let Some(a) = align {
        for para in &mut body.paragraphs {
            para.props.align = Some(a);
        }
    }
    Ok(())
}

impl OfficeDoc for SlideDeck {
    fn notes(&self, page: u32) -> Option<String> {
        let pres = self.pres();
        let slide = pres.slides.get(page as usize)?;
        Some(slide.notes.text().trim().to_string())
    }

    fn info(&self, id: u64) -> DocumentInfo {
        let (p, dirty, undo, redo, generation) = {
            let s = self.lock();
            (s.pres.clone(), !Arc::ptr_eq(&s.pres, &s.saved), !s.undo.is_empty(), !s.redo.is_empty(), s.generation)
        };
        let (w, h) = (p.slide_size.width as f32, p.slide_size.height as f32);
        let some = |v: &str| (!v.trim().is_empty()).then(|| v.to_string());
        DocumentInfo {
            id,
            kind: DocumentKind::Slides,
            name: self.name.clone(),
            path: Some(self.path.clone()),
            pages: (0..p.slides.len()).map(|i| PageInfo { width: w, height: h, label: (i + 1).to_string(), rotation: 0 }).collect(),
            title: some(&p.props.title),
            author: some(&p.props.author),
            subject: some(&p.props.subject),
            keywords: some(&p.props.keywords),
            creator: None,
            producer: None,
            pdf_version: String::new(),
            file_size: self.file_size,
            encrypted: self.encrypted,
            tagged: false,
            read_only_reason: self.read_only().map(str::to_string),
            allows_printing: true,
            allows_copying: true,
            allows_annotation: false,
            allows_form_filling: false,
            allows_assembly: false,
            dirty,
            undo: undo.then(|| "edit".to_string()),
            redo: redo.then(|| "edit".to_string()),
            fields: 0,
            has_outline: false,
            attachments: 0,
            signed: false,
            comments_hidden: false,
            generation,
        }
    }

    fn render_page(&self, page: u32, scale: f32, tile: Option<TileRect>) -> Result<RenderedImage, MobileError> {
        let pres = self.pres();
        let i = slide_at(&pres, page)?;
        let mut opts = RenderOpts { scale: f64::from(scale), threads: THREADS, ..RenderOpts::default() };
        if let Some(t) = tile {
            opts.offset = (-f64::from(t.x), -f64::from(t.y));
            opts.size = Some((t.width.max(1), t.height.max(1)));
        }
        let img = deckcraft_render::render_slide(&pres, i, &opts);
        if img.width == 0 || img.height == 0 {
            return Err(MobileError::Render(format!("slide {} could not be drawn", i + 1)));
        }
        Ok(RenderedImage { width: img.width, height: img.height, rgba: img.pixels })
    }

    fn page_text(&self, page: u32) -> Result<Arc<PageText>, MobileError> {
        let (pres, generation) = {
            let s = self.lock();
            (s.pres.clone(), s.generation)
        };
        let i = slide_at(&pres, page)?;
        let mut texts = self.texts.lock().unwrap_or_else(PoisonError::into_inner);
        if texts.0 != generation || texts.1.len() != pres.slides.len() {
            *texts = (generation, vec![None; pres.slides.len()]);
        }
        if let Some(Some(t)) = texts.1.get(i) {
            return Ok(t.clone());
        }
        let mut glyphs = Vec::new();
        for pt in deckcraft_render::place_slide(&pres, i).texts {
            for run in &pt.layout.runs {
                if run.size <= 0.0 {
                    continue;
                }
                for (gi, (gid, x, y)) in run.glyphs.iter().enumerate() {
                    // bullets draw no paragraph character
                    let Some((_, ch)) = run.cells.get(gi) else { continue };
                    if ch.is_whitespace() {
                        continue;
                    }
                    let next = run.glyphs.get(gi + 1).map(|g| g.1).filter(|n| n > x);
                    let x1 = next.unwrap_or(x + run.face.advance(*gid) * run.size / run.face.upem.max(1.0));
                    glyphs.push(text_glyph(ch.to_string(), *x, x1, *y, run.size, pt.transform));
                }
            }
        }
        let text = Arc::new(pdfcraft_render::text::layout(glyphs));
        if let Some(slot) = texts.1.get_mut(i) {
            *slot = Some(text.clone());
        }
        Ok(text)
    }

    /// The web and mail links of slide `page`, and its links to other slides (a slide of the deck,
    /// the next, the previous, the first or the last), which the viewer follows as page jumps.
    fn links(&self, page: u32) -> Result<Vec<LinkInfo>, MobileError> {
        let pres = self.pres();
        let i = slide_at(&pres, page)?;
        let last = pres.slides.len().saturating_sub(1);
        Ok(deckcraft_render::place_slide(&pres, i)
            .links
            .into_iter()
            .filter_map(|l| {
                let r = l.rect;
                let rect = vec![r.x0 as f32, r.y0 as f32, r.x1 as f32, r.y1 as f32];
                let jump = |to: usize| Some(LinkInfo { rect: rect.clone(), uri: None, page: Some(to as u32), top: None });
                match &l.link.action {
                    Action::Url { url } if is_web_link(url) => Some(LinkInfo { rect, uri: Some(url.clone()), page: None, top: None }),
                    Action::Slide { slide } => pres.slide_index(*slide).and_then(jump),
                    Action::NextSlide if i < last => jump(i + 1),
                    Action::PreviousSlide if i > 0 => jump(i - 1),
                    Action::FirstSlide => jump(0),
                    Action::LastSlide => jump(last),
                    _ => None,
                }
            })
            .collect())
    }

    fn export(&self, format: &str) -> Result<Vec<u8>, MobileError> {
        match format {
            "pdf" => deckcraft_pdf::export(&self.pres(), &deckcraft_pdf::PdfOptions::default()).map_err(|e| MobileError::Command(e.to_string())),
            "pptx" => deckcraft_pptx::export(&self.pres()).map_err(|e| MobileError::Command(e.to_string())),
            _ => Err(crate::office::unknown_format(DocumentKind::Slides, format)),
        }
    }

    fn release_memory(&self) {
        *self.texts.lock().unwrap_or_else(PoisonError::into_inner) = (0, Vec::new());
    }

    fn save(&self, path: &str) -> Result<(), MobileError> {
        if let Some(why) = self.read_only() {
            return Err(MobileError::Command(why.into()));
        }
        let pres = self.pres();
        let bytes = deckcraft_pptx::export(&pres).map_err(|e| MobileError::Command(e.to_string()))?;
        std::fs::write(path, bytes).map_err(|e| MobileError::Command(format!("{path}: {e}")))?;
        self.lock().saved = pres;
        Ok(())
    }

    fn as_slides(&self) -> Option<&SlideDeck> {
        Some(self)
    }
}
