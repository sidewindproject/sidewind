/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.local.followedplaylists

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonParserException
import com.grack.nanojson.JsonWriter

/** A playlist whose new videos are shown in the feed. */
data class FollowedPlaylist(val url: String, val name: String)

/**
 * Which subscribed channels are followed only through some of their playlists. A channel that
 * isn't in here is followed as a whole, so no channel is ever kept with an empty list.
 *
 * Immutable, and without Android types so it can be unit tested on the JVM.
 */
class FollowedPlaylists private constructor(
    private val byChannel: Map<String, List<FollowedPlaylist>>
) {
    /** @return the channel's followed playlists, or an empty list if all of it is followed */
    fun of(serviceId: Int, channelUrl: String): List<FollowedPlaylist> = byChannel[key(serviceId, channelUrl)].orEmpty()

    /** @return the URL of the channel the playlist is followed through, or null if it isn't */
    fun channelOf(serviceId: Int, playlistUrl: String): String? {
        val prefix = key(serviceId, "")
        return byChannel.entries
            .firstOrNull { (key, playlists) ->
                key.startsWith(prefix) && playlists.any { it.url == playlistUrl }
            }
            ?.key?.removePrefix(prefix)
    }

    fun with(serviceId: Int, channelUrl: String, playlist: FollowedPlaylist): FollowedPlaylists {
        val others = of(serviceId, channelUrl).filter { it.url != playlist.url }
        return FollowedPlaylists(byChannel + (key(serviceId, channelUrl) to others + playlist))
    }

    /** Removing a channel's last playlist means the channel is followed as a whole again. */
    fun without(serviceId: Int, channelUrl: String, playlistUrl: String): FollowedPlaylists {
        val others = of(serviceId, channelUrl).filter { it.url != playlistUrl }
        return if (others.isEmpty()) {
            withoutChannel(serviceId, channelUrl)
        } else {
            FollowedPlaylists(byChannel + (key(serviceId, channelUrl) to others))
        }
    }

    fun withoutChannel(serviceId: Int, channelUrl: String): FollowedPlaylists = FollowedPlaylists(byChannel - key(serviceId, channelUrl))

    fun toJson(): String {
        val root = JsonObject()
        byChannel.forEach { (key, playlists) ->
            val array = JsonArray()
            playlists.forEach { playlist ->
                val item = JsonObject()
                item[URL] = playlist.url
                item[NAME] = playlist.name
                array.add(item)
            }
            root[key] = array
        }
        return JsonWriter.string(root)
    }

    companion object {
        private const val URL = "url"
        private const val NAME = "name"

        val EMPTY = FollowedPlaylists(emptyMap())

        private fun key(serviceId: Int, channelUrl: String) = "$serviceId:$channelUrl"

        /** Anything that can't be read is left out. */
        fun fromJson(json: String?): FollowedPlaylists {
            if (json.isNullOrBlank()) {
                return EMPTY
            }
            val root = try {
                JsonParser.`object`().from(json)
            } catch (e: JsonParserException) {
                return EMPTY
            } catch (e: StackOverflowError) {
                // the parser calls itself for each level, and a broken backup can have many
                return EMPTY
            }
            return FollowedPlaylists(
                root.mapValues { (_, value) ->
                    (value as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull {
                        val url = it.getString(URL) ?: return@mapNotNull null
                        FollowedPlaylist(url, it.getString(NAME, ""))
                    }
                }.filterValues { it.isNotEmpty() }
            )
        }
    }
}
