package dev.lavalink.youtube.track.format;

import com.sedmelluq.discord.lavaplayer.tools.JsonBrowser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.StringJoiner;
import java.util.function.Predicate;

import static com.sedmelluq.discord.lavaplayer.container.Formats.MIME_AUDIO_WEBM;

public class TrackFormats {
    private final List<StreamFormat> formats;
    private final String playerScriptUrl;
    @Nullable
    private final Float loudnessDb;

    public TrackFormats(@NotNull List<StreamFormat> formats,
                        @NotNull String playerScriptUrl) {
        this(formats, playerScriptUrl, null);
    }

    public TrackFormats(@NotNull List<StreamFormat> formats,
                        @NotNull String playerScriptUrl,
                        @Nullable Float loudnessDb) {
        this.formats = formats;
        this.playerScriptUrl = playerScriptUrl;
        this.loudnessDb = loudnessDb;
    }

    @NotNull
    public List<StreamFormat> getFormats() {
        return this.formats;
    }

    @NotNull
    public String getPlayerScriptUrl() {
        return playerScriptUrl;
    }

    @Nullable
    public Float getLoudnessDb() {
        return loudnessDb;
    }

    /**
     * Extracts track loudness relative to YouTube's -14.0 LUFS target from Innertube's
     * {@code playerConfig.audioConfig}. Falls back to {@code perceptualLoudnessDb + 14.0}
     * when {@code loudnessDb} is absent or unparseable.
     */
    @Nullable
    public static Float extractLoudnessDb(@NotNull JsonBrowser json) {
        JsonBrowser audioConfig = json.get("playerConfig").get("audioConfig");
        if (audioConfig.isNull()) {
            return null;
        }

        Float loudnessDb = parseFloat(audioConfig.get("loudnessDb"));
        if (loudnessDb != null) {
            return loudnessDb;
        }

        Float perceptualLoudnessDb = parseFloat(audioConfig.get("perceptualLoudnessDb"));
        if (perceptualLoudnessDb != null) {
            return perceptualLoudnessDb + 14.0f;
        }

        return null;
    }

    @Nullable
    private static Float parseFloat(@NotNull JsonBrowser node) {
        if (node.isNull()) {
            return null;
        }
        String text = node.text();
        if (text == null || text.trim().isEmpty()) {
            return null;
        }
        try {
            float value = Float.parseFloat(text.trim());
            return Float.isFinite(value) ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @NotNull
    public StreamFormat getBestFormat() {
        // Videos with auto-dubbed audio carry the original track alongside the dubs, and
        // YouTube flags as default the track in the requester's language -- English when
        // no language is sent -- so the default is often a dub. Prefer the original.
        StreamFormat bestFormat = findBestFormat(StreamFormat::isOriginalAudioTrack);

        if (bestFormat == null) {
            bestFormat = findBestFormat(StreamFormat::isDefaultAudioTrack);
        }

        if (bestFormat == null) {
            StringJoiner joiner = new StringJoiner(", ");
            formats.forEach(format -> joiner.add(format.getType().toString()));
            throw new RuntimeException("No supported audio streams available, available types: " + joiner);
        }

        return bestFormat;
    }

    private StreamFormat findBestFormat(Predicate<StreamFormat> filter) {
        StreamFormat bestFormat = null;

        for (StreamFormat format : formats) {
            if (filter.test(format) && isBetterFormat(format, bestFormat)) {
                bestFormat = format;
            }
        }

        return bestFormat;
    }

    private static boolean isBetterFormat(StreamFormat format, StreamFormat other) {
        FormatInfo info = format.getInfo();

        if (info == null) {
            return false;
        } else if (other == null) {
            return true;
        } else if (MIME_AUDIO_WEBM.equals(info.mimeType) && format.getAudioChannels() > 2) {
            // Opus with more than 2 audio channels is unsupported by LavaPlayer currently.
            return false;
        } else if (info.ordinal() != other.getInfo().ordinal()) {
            return info.ordinal() < other.getInfo().ordinal();
        } else if (format.isDrc() && !other.isDrc()) {
            // prefer non-drc formats
            // IF ANYTHING BREAKS/SOUNDS BAD, REMOVE THIS
            return false;
        } else {
            return format.getBitrate() > other.getBitrate();
        }
    }
}
