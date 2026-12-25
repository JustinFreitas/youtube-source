package dev.lavalink.youtube.track

import com.sedmelluq.discord.lavaplayer.container.common.ReplayGainTools
import spock.lang.Specification
import spock.lang.Unroll

class YoutubeAudioTrackSpec extends Specification {

    @Unroll
    def "buildReplayGainTags maps loudnessDb #loudnessDb to #expectedTag"() {
        expect:
        YoutubeAudioTrack.buildReplayGainTags(loudnessDb, false) == [(ReplayGainTools.TRACK_GAIN_TAG): expectedTag]

        where:
        loudnessDb || expectedTag
        0.0f       || "-4.00 dB"
        6.0f       || "-10.00 dB"
        -4.0f      || "0.00 dB"
        -12.0f     || "6.00 dB"   // +8.0 clamped to +6.0 dB
        -25.0f     || "6.00 dB"   // +21.0 clamped to +6.0 dB
        24.0f      || "-24.00 dB" // -28.0 clamped to -24.0 dB
    }

    def "buildReplayGainTags skips DRC streams and null or non-finite values"() {
        expect:
        YoutubeAudioTrack.buildReplayGainTags(2.0f, true).isEmpty()
        YoutubeAudioTrack.buildReplayGainTags(null, false).isEmpty()
        YoutubeAudioTrack.buildReplayGainTags(Float.NaN, false).isEmpty()
        YoutubeAudioTrack.buildReplayGainTags(Float.POSITIVE_INFINITY, false).isEmpty()
    }
}
