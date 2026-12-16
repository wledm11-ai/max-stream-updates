package com.maxstream.tv.core

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "subscriptions")
data class Subscription(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val server: String = "",
    val username: String = "",
    val password: String = "",
    val m3uUrl: String = "",
    val type: String = "XTREAM"
)

@Entity(tableName = "categories", primaryKeys = ["subscriptionId", "kind", "id"])
data class Category(val subscriptionId: String, val kind: String, val id: String, val name: String)

@Entity(tableName = "media", primaryKeys = ["subscriptionId", "kind", "id"],
    indices = [
        Index(value = ["subscriptionId", "kind", "categoryId"]),
        Index(value = ["subscriptionId", "kind", "providerOrder"]),
        Index(value = ["subscriptionId", "kind", "updatedAt"]),
        Index(value = ["subscriptionId", "kind", "title"]),
        Index(value = ["subscriptionId", "kind", "tmdbId"])
    ])
data class MediaEntry(
    val subscriptionId: String, val kind: String, val id: String,
    val categoryId: String = "", val title: String,
    val poster: String = "", val backdrop: String = "", val overview: String = "",
    val rating: Double = 0.0, val ratingSource: String = "IPTV", val year: String = "", val genre: String = "",
    val tmdbId: Int = 0, val imdbId: String = "", val extension: String = "mp4",
    val url: String = "", val favorite: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    /** Zero-based position in the provider response; metadata updates never change it. */
    val providerOrder: Int = 0
)

data class Episode(val id: String, val title: String, val season: Int, val number: Int,
    val extension: String = "mp4", val url: String = "", val tmdbId: Int = 0)

data class CastMember(
    val id: Int,
    val name: String,
    val character: String = "",
    val photo: String = ""
)

data class WatchRecord(
    val subscriptionId: String, val kind: String, val itemId: String,
    val positionMs: Long, val durationMs: Long, val updatedAt: Long = System.currentTimeMillis(),
    val profileId: String = "main"
)

data class ViewerProfile(
    val id: String,
    val name: String,
    val avatar: String = ""
)

@Entity(tableName = "metadata", primaryKeys = ["subscriptionId", "kind", "id", "language"])
data class MetadataCache(val subscriptionId: String, val kind: String, val id: String,
    val language: String, val payload: String, val expiresAt: Long)
