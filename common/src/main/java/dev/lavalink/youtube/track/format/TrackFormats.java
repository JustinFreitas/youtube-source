package dev.lavalink.youtube.track.format;

import com.sedmelluq.discord.lavaplayer.tools.JsonBrowser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.StringJoiner;

import static com.sedmelluq.discord.lavaplayer.container.Formats.MIME_AUDIO_WEBM;

public class TrackFormats {
    private final List<StreamFormat> formats;
    private final String playerScriptUrl;
    private final String serverAbrStreamingUrl;
    private final String videoPlaybackUstreamerConfig;
    @Nullable
    private final Float loudnessDb;

    public TrackFormats(@NotNull List<StreamFormat> formats,
                        @NotNull String playerScriptUrl) {
        this(formats, playerScriptUrl, null, null, null);
    }

    public TrackFormats(@NotNull List<StreamFormat> formats,
                        @NotNull String playerScriptUrl,
                        @Nullable Float loudnessDb) {
        this(formats, playerScriptUrl, null, null, loudnessDb);
    }

    public TrackFormats(@NotNull List<StreamFormat> formats,
                        @NotNull String playerScriptUrl,
                        @Nullable String serverAbrStreamingUrl,
                        @Nullable String videoPlaybackUstreamerConfig) {
        this(formats, playerScriptUrl, serverAbrStreamingUrl, videoPlaybackUstreamerConfig, null);
    }

    public TrackFormats(@NotNull List<StreamFormat> formats,
                        @NotNull String playerScriptUrl,
                        @Nullable String serverAbrStreamingUrl,
                        @Nullable String videoPlaybackUstreamerConfig,
                        @Nullable Float loudnessDb) {
        this.formats = formats;
        this.playerScriptUrl = playerScriptUrl;
        this.serverAbrStreamingUrl = serverAbrStreamingUrl;
        this.videoPlaybackUstreamerConfig = videoPlaybackUstreamerConfig;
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

    /**
     * @return The server ABR streaming URL used for SABR playback, or {@code null} if unavailable.
     */
    @Nullable
    public String getServerAbrStreamingUrl() {
        return serverAbrStreamingUrl;
    }

    /**
     * @return The base64 videoPlaybackUstreamerConfig required for SABR requests, or {@code null}.
     */
    @Nullable
    public String getVideoPlaybackUstreamerConfig() {
        return videoPlaybackUstreamerConfig;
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
        // YouTube only flags the original track ("... original") when a video has auto-dubbed
        // audio tracks. Videos without dubs have none flagged, so keep using the default track.
        boolean hasOriginalAudioTrack = formats.stream().anyMatch(StreamFormat::isOriginalAudioTrack);

        StreamFormat bestFormat = null;

        for (StreamFormat format : formats) {
            if (hasOriginalAudioTrack) {
                if (!format.isOriginalAudioTrack()) {
                    continue;
                }
            } else if (!format.isDefaultAudioTrack()) {
                continue;
            }

            if (isBetterFormat(format, bestFormat)) {
                bestFormat = format;
            }
        }

        if (bestFormat == null) {
            StringJoiner joiner = new StringJoiner(", ");
            formats.forEach(format -> joiner.add(format.getType().toString()));
            throw new RuntimeException("No supported audio streams available, available types: " + joiner);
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
