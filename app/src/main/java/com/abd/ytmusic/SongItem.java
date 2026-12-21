package com.abd.ytmusic;

import android.os.Parcel;
import android.os.Parcelable;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Objects;

public class SongItem implements Parcelable {

    public static final int SOURCE_YOUTUBE = 0;
    public static final int SOURCE_RADIO = 1;
    // ⭐ تسجيلات الراديو
    public static final int SOURCE_RECORDING = 2;

    private final String videoId;
    private final String title;
    private final String channel;
    private final String thumbnailUrl;
    private final String duration;
    private String audioUrl;
    private boolean isLive;

    private int sourceType = SOURCE_YOUTUBE;
    private String stationUuid = "";
    private String radioBitrate = "";
    private String radioCountry = "";
    private String radioTags = "";

    public SongItem(String videoId, String title, String channel, String thumbnailUrl, String duration) {
        this(videoId, title, channel, thumbnailUrl, duration, "", false);
    }

    public SongItem(String videoId, String title, String channel, String thumbnailUrl, String duration, String audioUrl) {
        this(videoId, title, channel, thumbnailUrl, duration, audioUrl, false);
    }

    public SongItem(String videoId, String title, String channel, String thumbnailUrl, String duration, String audioUrl, boolean isLive) {
        this(videoId, title, channel, thumbnailUrl, duration, audioUrl, isLive, SOURCE_YOUTUBE);
    }

    public SongItem(String videoId, String title, String channel, String thumbnailUrl,
                    String duration, String audioUrl, boolean isLive, int sourceType) {
        this.videoId = videoId != null ? videoId : "";
        this.title = title != null ? title : "";
        this.channel = channel != null ? channel : "";
        this.duration = duration != null ? duration : "";
        this.audioUrl = audioUrl != null ? audioUrl : "";
        this.thumbnailUrl = (thumbnailUrl == null || thumbnailUrl.equalsIgnoreCase("null")) ? "" : thumbnailUrl;
        this.isLive = isLive;
        this.sourceType = sourceType;
    }

    protected SongItem(Parcel in) {
        videoId = in.readString();
        title = in.readString();
        channel = in.readString();
        thumbnailUrl = in.readString();
        duration = in.readString();
        audioUrl = in.readString();
        isLive = in.readByte() != 0;
        sourceType = in.readInt();
        stationUuid = in.readString();
        radioBitrate = in.readString();
        radioCountry = in.readString();
        radioTags = in.readString();
    }

    public static final Creator<SongItem> CREATOR = new Creator<SongItem>() {
        @Override
        public SongItem createFromParcel(Parcel in) {
            return new SongItem(in);
        }

        @Override
        public SongItem[] newArray(int size) {
            return new SongItem[size];
        }
    };

    public String getVideoId() { return videoId; }
    public String getTitle() { return title; }
    public String getChannel() { return channel; }
    public String getThumbnailUrl() { return thumbnailUrl; }
    public String getDuration() { return duration; }
    public String getAudioUrl() { return audioUrl; }
    public boolean isLive() { return isLive; }

    public int getSourceType() { return sourceType; }
    public String getStationUuid() { return stationUuid; }
    public String getRadioBitrate() { return radioBitrate; }
    public String getRadioCountry() { return radioCountry; }
    public String getRadioTags() { return radioTags; }

    public void setAudioUrl(String audioUrl) {
        this.audioUrl = audioUrl != null ? audioUrl : "";
    }

    public void setLive(boolean live) {
        this.isLive = live;
    }

    public void setSourceType(int sourceType) {
        this.sourceType = sourceType;
    }

    public void setStationUuid(String stationUuid) {
        this.stationUuid = stationUuid != null ? stationUuid : "";
    }

    public void setRadioBitrate(String radioBitrate) {
        this.radioBitrate = radioBitrate != null ? radioBitrate : "";
    }

    public void setRadioCountry(String radioCountry) {
        this.radioCountry = radioCountry != null ? radioCountry : "";
    }

    public void setRadioTags(String radioTags) {
        this.radioTags = radioTags != null ? radioTags : "";
    }

    public boolean isRadio() {
        return sourceType == SOURCE_RADIO;
    }

    // ⭐ هل هذا تسجيل راديو محلي؟
    public boolean isRecording() {
        return sourceType == SOURCE_RECORDING;
    }

    public boolean isOffline() {
        return audioUrl != null && audioUrl.startsWith("/");
    }

    public JSONObject toJsonObject() {
        try {
            JSONObject json = new JSONObject();
            json.put("videoId", videoId);
            json.put("stream_endpoint", (audioUrl != null && !audioUrl.isEmpty()) ? audioUrl : videoId);
            json.put("title", title);
            json.put("channel", channel);
            json.put("artist", channel);
            json.put("thumbnailUrl", thumbnailUrl);
            json.put("artwork", thumbnailUrl);
            json.put("duration", duration);
            json.put("audioUrl", audioUrl);
            json.put("isLive", isLive);
            json.put("sourceType", sourceType);
            json.put("stationUuid", stationUuid);
            json.put("radioBitrate", radioBitrate);
            json.put("radioCountry", radioCountry);
            json.put("radioTags", radioTags);
            return json;
        } catch (JSONException e) {
            return null;
        }
    }

    public String toJsonString() {
        JSONObject json = toJsonObject();
        return json != null ? json.toString() : "";
    }

    public static SongItem fromJsonObject(JSONObject json) {
        if (json == null) return null;

        String id = json.optString("videoId", json.optString("id", ""));
        String title = json.optString("title", "");
        String artist = json.optString("channel", json.optString("artist", "مجهول"));
        String thumb = json.optString("thumbnailUrl", json.optString("artwork", json.optString("thumbUrl", "")));
        String dur = json.optString("duration", "");
        boolean live = json.optBoolean("isLive", false);

        int sourceType = json.optInt("sourceType", SOURCE_YOUTUBE);
        String stationUuid = json.optString("stationUuid", "");
        String radioBitrate = json.optString("radioBitrate", "");
        String radioCountry = json.optString("radioCountry", "");
        String radioTags = json.optString("radioTags", "");

        String stream = json.optString("audioUrl", "");
        if (stream.isEmpty()) stream = json.optString("stream_endpoint", "");
        if (stream.isEmpty()) stream = json.optString("localAudioPath", "");
        if (stream.isEmpty()) stream = id;

        SongItem item = new SongItem(id, title, artist, thumb, dur, stream, live, sourceType);
        item.setStationUuid(stationUuid);
        item.setRadioBitrate(radioBitrate);
        item.setRadioCountry(radioCountry);
        item.setRadioTags(radioTags);
        return item;
    }

    public static SongItem fromJsonString(String jsonString) {
        if (jsonString == null || jsonString.trim().isEmpty()) return null;
        try {
            return fromJsonObject(new JSONObject(jsonString));
        } catch (JSONException e) {
            return null;
        }
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeString(videoId);
        dest.writeString(title);
        dest.writeString(channel);
        dest.writeString(thumbnailUrl);
        dest.writeString(duration);
        dest.writeString(audioUrl);
        dest.writeByte((byte) (isLive ? 1 : 0));
        dest.writeInt(sourceType);
        dest.writeString(stationUuid);
        dest.writeString(radioBitrate);
        dest.writeString(radioCountry);
        dest.writeString(radioTags);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        SongItem songItem = (SongItem) o;
        return Objects.equals(videoId, songItem.videoId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(videoId);
    }

    @Override
    public String toString() {
        return "SongItem{" +
                "videoId='" + videoId + '\'' +
                ", title='" + title + '\'' +
                ", channel='" + channel + '\'' +
                ", isLive=" + isLive +
                ", sourceType=" + sourceType +
                '}';
    }
}