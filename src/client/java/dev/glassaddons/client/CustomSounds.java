package dev.glassaddons.client;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.LineEvent;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import org.lwjgl.stb.STBVorbis;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.libc.LibCStdlib;

/**
 * Your own sound packs: folders in config/glassaddons/soundpacks with .ogg / .mp3 / .wav files named after the
 * moment they play at (proc1.ogg, combo_250.mp3, break.wav, ...). Several files for one moment (proc1_2.ogg,
 * proc1 (3).mp3) are picked at random. Files are decoded once in the background and played straight to your
 * speakers (Minecraft itself only plays .ogg from resource packs).
 */
public final class CustomSounds {
	private CustomSounds() {}

	public static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("glassaddons").resolve("soundpacks");

	/** Every file name a pack can use, with what it's for (shown in the menu and the README). */
	public static final String[][] SLOTS = {
			{"break", "breaking a gemstone or mithril (replaces the normal sound, needs Custom break sound ON)"},
			{"proc", "any PRISTINE! proc that has no file of its own size"},
			{"proc1", "1x PRISTINE! proc"},
			{"proc2", "2x proc"},
			{"proc3", "3x proc"},
			{"proc4", "4x proc"},
			{"proc5", "5x+ proc"},
			{"chest_found", "a treasure chest spawns in the Crystal Hollows (replaces Hypixel's sound)"},
			{"combo_rankup", "combo meter rank goes up"},
			{"combo_milestone", "combo milestone (every 25/50/75/100)"},
			{"combo_250", "every 250 combo"},
			{"combo_1000", "every 1000 combo"},
			{"combo_best", "new personal best combo"},
			{"combo_over", "combo ended"},
			{"combo_nudge", "\"only X more to beat your best\""}};

	public static final String[] EXTENSIONS = {"ogg", "mp3", "wav", "aiff", "aif", "au"};
	/** Longer files are cut off here (they're for short effects; also keeps memory use small). */
	private static final double MAX_SECONDS = 12;
	/** At most this many custom sounds at once (fast mining can trigger a lot). */
	private static final int MAX_PLAYING = 16;

	public record Pack(String name, Map<String, List<Path>> slots, List<String> unknown) {
		public int fileCount() {
			int n = 0;
			for (List<Path> l : slots.values()) n += l.size();
			return n;
		}
	}

	private record Pcm(byte[] data, AudioFormat format, double seconds) {}

	/** The recordings behind the built-in Winter style (in the mod's jar; no folder can have this name). */
	public static final String WINTER = "/winter";
	private static volatile Pack winter;
	private static volatile List<Pack> packs = List.of();
	private static final Map<Path, Pcm> CACHE = new ConcurrentHashMap<>();
	private static final Map<Path, String> ERRORS = new ConcurrentHashMap<>();
	/** Daemon threads, so they never keep the game from closing. */
	private static final ExecutorService WORKER = Executors.newFixedThreadPool(2, r -> {
		Thread t = new Thread(r, "Glass Addons sounds");
		t.setDaemon(true);
		return t;
	});
	private static final AtomicInteger PLAYING = new AtomicInteger();
	private static final AtomicInteger PLAYED = new AtomicInteger();
	private static volatile String lastSlot = "";
	private static final java.util.Random RANDOM = new java.util.Random();

	// ---------------------------------------------------------------- packs

	/** Scans the folder again (and makes it, with a README, if it isn't there yet). */
	public static void reload() {
		try {
			Files.createDirectories(DIR);
			Path readme = DIR.resolve("README.txt");
			if (!Files.exists(readme)) Files.writeString(readme, readme());
		} catch (IOException e) {
			GlassAddonsClient.LOGGER.warn("Could not create {}", DIR, e);
		}
		List<Pack> found = new ArrayList<>();
		try (Stream<Path> dirs = Files.list(DIR)) {
			for (Path d : dirs.filter(Files::isDirectory).sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT))).toList()) {
				Pack p = scan(d);
				if (p.fileCount() > 0 || !p.unknown().isEmpty()) found.add(p);
			}
		} catch (IOException e) {
			GlassAddonsClient.LOGGER.warn("Could not read {}", DIR, e);
		}
		packs = List.copyOf(found);
		CACHE.clear();
		ERRORS.clear();
		try {
			Path dir = FabricLoader.getInstance().getModContainer("glassaddons").flatMap(m -> m.findPath("glassaddons_sounds/Winter")).orElse(null);
			if (dir != null) winter = scan(dir);
		} catch (IOException e) {
			GlassAddonsClient.LOGGER.warn("Could not read the Winter sounds", e);
		}
		preload(WINTER);
		preload(GlassConfig.get().funSoundPack);
		preload(GlassConfig.get().comboSoundPack);
		preload(GlassConfig.get().mithrilSoundPack);
	}

	private static Pack scan(Path dir) throws IOException {
		Map<String, List<Path>> slots = new LinkedHashMap<>();
		List<String> unknown = new ArrayList<>();
		try (Stream<Path> files = Files.list(dir)) {
			for (Path f : files.filter(Files::isRegularFile).sorted().toList()) {
				String file = f.getFileName().toString();
				int dot = file.lastIndexOf('.');
				if (dot <= 0) continue;
				String ext = file.substring(dot + 1).toLowerCase(Locale.ROOT);
				if (!List.of(EXTENSIONS).contains(ext)) {
					if (!file.equalsIgnoreCase("readme.txt")) unknown.add(file);
					continue;
				}
				String slot = slotOf(file.substring(0, dot));
				if (slot == null) unknown.add(file);
				else slots.computeIfAbsent(slot, k -> new ArrayList<>()).add(f);
			}
		}
		return new Pack(dir.getFileName().toString(), slots, unknown);
	}

	/** "proc1", "proc1_2", "proc1-3", "proc1 (4)" -> "proc1"; anything else -> null. */
	static String slotOf(String baseName) {
		String b = baseName.toLowerCase(Locale.ROOT).trim();
		for (String[] s : SLOTS) {
			if (b.equals(s[0]) || b.startsWith(s[0]) && VARIANT.matcher(b.substring(s[0].length())).matches()) {
				return s[0];
			}
		}
		return null;
	}

	/** What may follow a moment's name for extra variants: "_2", "-3", " (4)". */
	private static final Pattern VARIANT = Pattern.compile("[ _-]\\(?\\d+\\)?");

	public static List<Pack> packs() {
		return packs;
	}

	public static Pack find(String name) {
		if (name == null || name.isEmpty()) return null;
		if (name.equals(WINTER)) return winter;
		for (Pack p : packs) if (p.name().equals(name)) return p;
		return null;
	}

	public static String[] names() {
		return packs.stream().map(Pack::name).toArray(String[]::new);
	}

	/** Why a file couldn't be played, if it couldn't. */
	public static String error(Path file) {
		return ERRORS.get(file);
	}

	/** Decodes a pack's files in the background, so the first play has no delay. */
	public static void preload(String packName) {
		Pack p = find(packName);
		if (p == null) return;
		for (List<Path> l : p.slots().values()) {
			for (Path f : l) WORKER.submit(() -> pcm(f));
		}
	}

	// ---------------------------------------------------------------- playing

	/**
	 * Plays the first of these moments the pack has a file for. Returns false if it has none (then the caller
	 * plays the built-in sound).
	 */
	public static boolean play(String packName, float volume, String... chain) {
		return play(packName, volume, 1f, chain);
	}

	/** Like play, but faster and higher by this pitch multiplier (1 = normal). */
	public static boolean play(String packName, float volume, float pitch, String... chain) {
		Pack p = find(packName);
		if (p == null) return false;
		for (String slot : chain) {
			List<Path> files = p.slots().get(slot);
			if (files == null) continue;
			// Files that turned out unreadable are skipped (then the next moment in the chain is tried).
			files = files.stream().filter(f -> !ERRORS.containsKey(f)).toList();
			if (files.isEmpty()) continue;
			Path f = files.get(RANDOM.nextInt(files.size()));
			lastSlot = slot;
			float vol = volume * PristineFx.master();
			Minecraft mc = Minecraft.getInstance();
			if (mc.options != null) vol *= mc.options.getFinalSoundSourceVolume(SoundSource.MASTER);
			if (vol <= 0.001f) return true;
			float v = vol;
			WORKER.submit(() -> {
				Pcm pcm = pcm(f);
				if (pcm != null) output(pcm, v, pitch);
			});
			return true;
		}
		return false;
	}

	/** Moments to try for a proc of this size: its own, then smaller ones, then "proc". */
	public static String[] procChain(int mult) {
		int m = Math.clamp(mult, 1, 5);
		String[] c = new String[m + 1];
		for (int i = 0; i < m; i++) c[i] = "proc" + (m - i);
		c[m] = "proc";
		return c;
	}

	/** Moments for a treasure chest spawning. */
	public static String[] chestFoundChain() {
		return new String[] {"chest_found", "combo_250", "combo_milestone"};
	}

	/** Moments for a combo sound level (see PristineFx.comboSound). */
	public static String[] comboChain(int level) {
		return switch (level) {
			case -1 -> new String[] {"combo_rankup"};
			case 1 -> new String[] {"combo_250", "combo_milestone"};
			case 2 -> new String[] {"combo_1000", "combo_250", "combo_milestone"};
			case 3 -> new String[] {"combo_best", "combo_milestone"};
			case 4 -> new String[] {"combo_over"};
			case 5 -> new String[] {"combo_nudge"};
			default -> new String[] {"combo_milestone"};
		};
	}

	private static void output(Pcm pcm, float volume, float pitch) {
		if (PLAYING.get() >= MAX_PLAYING) return;
		PLAYED.incrementAndGet();
		try {
			Clip clip = AudioSystem.getClip();
			AudioFormat f = pcm.format();
			if (Math.abs(pitch - 1f) > 0.001f) {
				// Higher pitch = play the samples faster (like a record sped up), the way Minecraft pitches sounds.
				f = new AudioFormat(f.getEncoding(), f.getSampleRate() * pitch, f.getSampleSizeInBits(), f.getChannels(),
						f.getFrameSize(), f.getFrameRate() * pitch, f.isBigEndian());
			}
			try {
				clip.open(f, pcm.data(), 0, pcm.data().length);
			} catch (Exception unsupported) {
				clip.open(pcm.format(), pcm.data(), 0, pcm.data().length); // this sample rate isn't supported: normal pitch
			}
			if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
				FloatControl gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
				float db = (float) (20 * Math.log10(Math.max(volume, 1e-4)));
				gain.setValue(Math.clamp(db, gain.getMinimum(), gain.getMaximum()));
			}
			PLAYING.incrementAndGet();
			clip.addLineListener(e -> {
				if (e.getType() == LineEvent.Type.STOP) {
					WORKER.submit(() -> {
						clip.close();
						PLAYING.decrementAndGet();
					});
				}
			});
			clip.start();
		} catch (Exception | LinkageError e) {
			GlassAddonsClient.LOGGER.debug("Could not play custom sound", e);
		}
	}

	private static Pcm pcm(Path f) {
		Pcm cached = CACHE.get(f);
		if (cached != null || ERRORS.containsKey(f)) return cached;
		try {
			Pcm p = decode(f);
			CACHE.put(f, p);
			return p;
		} catch (Exception | LinkageError e) {
			ERRORS.put(f, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
			GlassAddonsClient.LOGGER.warn("Glass Addons: could not read sound {}: {}", f, e.toString());
			return null;
		}
	}

	// ---------------------------------------------------------------- decoding

	/** For tests and the menu: decodes a file now, returns its length in seconds. */
	public static double decodeSeconds(Path f) throws Exception {
		return decode(f).seconds();
	}

	private static Pcm decode(Path f) throws Exception {
		if (Files.size(f) > 64L * 1024 * 1024) throw new IOException("file is too big (over 64 MB)");
		String name = f.getFileName().toString().toLowerCase(Locale.ROOT);
		if (name.endsWith(".ogg")) return decodeOgg(f);
		if (name.endsWith(".mp3")) return decodeMp3(f);
		return decodeJava(f);
	}

	private static Pcm decodeOgg(Path f) throws IOException {
		byte[] bytes = Files.readAllBytes(f);
		ByteBuffer buf = MemoryUtil.memAlloc(bytes.length);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			buf.put(bytes).flip();
			IntBuffer channels = stack.mallocInt(1), rate = stack.mallocInt(1);
			ShortBuffer pcm = STBVorbis.stb_vorbis_decode_memory(buf, channels, rate);
			if (pcm == null) throw new IOException("not an Ogg Vorbis file (Opus .ogg files aren't supported)");
			try {
				int ch = channels.get(0), hz = rate.get(0);
				int max = (int) Math.min(pcm.remaining(), (long) (MAX_SECONDS * hz) * ch);
				byte[] out = new byte[max * 2];
				for (int i = 0; i < max; i++) {
					short s = pcm.get(i);
					out[2 * i] = (byte) s;
					out[2 * i + 1] = (byte) (s >> 8);
				}
				return pcm16(out, ch, hz);
			} finally {
				LibCStdlib.free(pcm);
			}
		} finally {
			MemoryUtil.memFree(buf);
		}
	}

	private static Pcm decodeMp3(Path f) throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		int ch = 0, hz = 0;
		try (InputStream in = new BufferedInputStream(Files.newInputStream(f))) {
			javazoom.jl.decoder.Bitstream bs = new javazoom.jl.decoder.Bitstream(in);
			javazoom.jl.decoder.Decoder dec = new javazoom.jl.decoder.Decoder();
			javazoom.jl.decoder.Header h;
			while ((h = bs.readFrame()) != null) {
				javazoom.jl.decoder.SampleBuffer sb = (javazoom.jl.decoder.SampleBuffer) dec.decodeFrame(h, bs);
				ch = sb.getChannelCount();
				hz = sb.getSampleFrequency();
				short[] s = sb.getBuffer();
				int n = sb.getBufferLength();
				for (int i = 0; i < n; i++) {
					out.write(s[i]);
					out.write(s[i] >> 8);
				}
				bs.closeFrame();
				if (out.size() >= MAX_SECONDS * hz * ch * 2) break;
			}
			bs.close();
		}
		if (ch == 0 || out.size() == 0) throw new IOException("no MP3 audio found");
		return pcm16(out.toByteArray(), ch, hz);
	}

	/** WAV / AIFF / AU through Java's own audio support. */
	private static Pcm decodeJava(Path f) throws Exception {
		try (AudioInputStream raw = AudioSystem.getAudioInputStream(f.toFile())) {
			AudioFormat src = raw.getFormat();
			int ch = Math.min(2, src.getChannels());
			int hz = (int) src.getSampleRate();
			AudioFormat target = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, src.getSampleRate(), 16, ch, ch * 2,
					src.getSampleRate(), false);
			try (AudioInputStream in = AudioSystem.getAudioInputStream(target, raw)) {
				long max = (long) (MAX_SECONDS * hz) * ch * 2;
				byte[] data = in.readNBytes((int) Math.min(max, Integer.MAX_VALUE - 8));
				if (data.length == 0) throw new IOException("no audio found");
				return pcm16(data, ch, hz);
			}
		}
	}

	private static Pcm pcm16(byte[] data, int channels, int hz) {
		if (channels > 2) { // keep the first two channels
			int frames = data.length / (channels * 2);
			byte[] st = new byte[frames * 4];
			for (int i = 0; i < frames; i++) System.arraycopy(data, i * channels * 2, st, i * 4, 4);
			data = st;
			channels = 2;
		}
		AudioFormat fmt = new AudioFormat(hz, 16, channels, true, false);
		return new Pcm(data, fmt, data.length / (double) (channels * 2 * hz));
	}

	// ---------------------------------------------------------------- tests

	public static int played() {
		return PLAYED.get();
	}

	public static String lastSlot() {
		return lastSlot;
	}

	// ---------------------------------------------------------------- readme

	public static String readme() {
		StringBuilder sb = new StringBuilder();
		sb.append("Glass Addons - custom sound packs\n");
		sb.append("=================================\n\n");
		sb.append("Make a folder in here (its name is the pack's name), put sound files in it, then pick the pack\n");
		sb.append("in the Glass Addons menu (Packs tab, or the Sound buttons on the Coins / Combo tabs).\n");
		sb.append("Press \"Reload packs\" in the menu after adding or changing files.\n\n");
		sb.append("Supported: .ogg (Vorbis), .mp3, .wav, .aiff, .au. Sounds longer than 12 seconds are cut off.\n\n");
		sb.append("Name each file after the moment it plays at:\n");
		for (String[] s : SLOTS) sb.append(String.format(Locale.ROOT, "  %-16s %s%n", s[0], s[1]));
		sb.append("\nSeveral files for one moment are picked at random: proc1.ogg, proc1_2.ogg, proc1 (3).mp3, ...\n");
		sb.append("Missing proc sizes use the next smaller one (proc4 -> proc3 -> ... -> proc).\n");
		sb.append("combo_1000 falls back to combo_250, then combo_milestone. combo_best falls back to combo_milestone.\n");
			sb.append("chest_found falls back to combo_250, then combo_milestone.\n");
		sb.append("Anything still missing plays the built-in sound style you had picked before.\n\n");
		sb.append("Example:\n  soundpacks/\n    My Pack/\n      break.ogg\n      proc1.mp3\n      proc1_2.mp3\n");
		sb.append("      proc5.wav\n      combo_milestone.ogg\n      combo_1000.mp3\n");
		return sb.toString();
	}
}
