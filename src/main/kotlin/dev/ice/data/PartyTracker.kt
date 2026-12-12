package dev.ice.data

import dev.ice.Ice.mc

/**
 * Упрощённый PartyApi из SkyHanni: состав пати отслеживается по сообщениям чата
 * (текст без цветовых кодов). Список участников можно обновить командой /p list.
 */
object PartyTracker {
    private val members = linkedSetOf<String>()

    /** Party leader's name, null = unknown (e.g. the game was started while in a party: /p list tells it). */
    var leader: String? = null
        private set

    private fun myName() = mc.player?.name?.string.orEmpty()

    /** true / false when known; null = unknown leader. */
    fun isLeader(): Boolean? = leader?.equals(myName(), ignoreCase = true)

    fun isInParty() = members.isNotEmpty()

    /** Names of the party members (for Chat Commands: !pt, !kick, ...). */
    fun memberNames(): List<String> = members.toList()

    private val youJoined = Regex("^You have joined (.+?)'s? party!$")
    private val othersJoined = Regex("^(.+) joined the party\\.$")
    private val partyingWith = Regex("^You'll be partying with: (.+)$")
    private val otherLeft = Regex("^(.+) has left the party\\.$")
    private val otherKicked = Regex("^(.+) has been removed from the party\\.$")
    private val otherOfflineKicked = Regex("^Kicked (.+) because they were offline\\.$")
    private val otherDisconnected = Regex("^(.+) was removed from your party because they disconnected\\.$")
    private val transferOnLeave = Regex("^The party was transferred to (.+) because (.+) left$")
    private val disbanded = Regex("^.+ has disbanded the party!$")
    private val youKicked = Regex("^You have been kicked from the party by .+$")
    private val membersStart = Regex("^Party Members \\(\\d+\\)$")
    private val memberList = Regex("^Party (?:Leader|Moderators|Members): (.+)$")
    private val partyFinderJoin = Regex("^Party Finder > (.+?) joined the (?:dungeon )?group!.*$")
    private val partyChat = Regex("^Party > (.+?): .*$")
    private val transferred = Regex("^The party was transferred to (.+?) by .+$")
    private val promotedToLeader = Regex("^.+ has promoted (.+) to Party Leader$")
    private val leaderLine = Regex("^Party Leader: (.+)$")
    private val youInvited = Regex("^(?:.+ )?You invited .+ to the party!.*$")

    private val partyLeftMessages = setOf(
        "You left the party.",
        "The party was disbanded because all invites expired and the party was empty.",
        "You are not currently in a party.",
        "You are not in a party.",
        "The party was disbanded because the party leader disconnected.",
    )

    fun onChat(raw: String) {
        val message = raw.trim()

        youJoined.find(message)?.let { add(it.groupValues[1]); leader = clean(it.groupValues[1]) }
        transferred.find(message)?.let { leader = clean(it.groupValues[1]) }
        promotedToLeader.find(message)?.let { leader = clean(it.groupValues[1]) }
        transferOnLeave.find(message)?.let { leader = clean(it.groupValues[1]) }
        leaderLine.find(message)?.let { leader = clean(it.groupValues[1]) }
        // Inviting into no party creates one: you lead it
        if (members.isEmpty() && leader == null && youInvited.matches(message)) leader = myName()
        // Hypixel's answer to a leader-only command
        if (message == "You are not this party's leader!" && isLeader() != false) leader = "?"
        othersJoined.find(message)?.let { add(it.groupValues[1]) }
        partyingWith.find(message)?.let { m -> m.groupValues[1].split(", ").forEach { add(it) } }
        partyFinderJoin.find(message)?.let { add(it.groupValues[1]) }
        partyChat.find(message)?.let { add(it.groupValues[1]) }

        otherLeft.find(message)?.let { remove(it.groupValues[1]) }
        otherKicked.find(message)?.let { remove(it.groupValues[1]) }
        otherOfflineKicked.find(message)?.let { remove(it.groupValues[1]) }
        otherDisconnected.find(message)?.let { remove(it.groupValues[1]) }
        transferOnLeave.find(message)?.let { remove(it.groupValues[2]) }

        if (disbanded.matches(message) || youKicked.matches(message) || message in partyLeftMessages) {
            members.clear()
            leader = null
        }

        if (membersStart.matches(message)) members.clear()
        memberList.find(message)?.let { m ->
            m.groupValues[1].split("●").forEach { add(it) }
        }
    }

    /** "[MVP+] Name" -> "Name" (как cleanPlayerName в SkyHanni). */
    private fun clean(name: String): String = cleanName(name)

    private fun cleanName(name: String): String = name.replace("●", "").trim().split(" ").last()

    private fun add(rawName: String) {
        val name = clean(rawName)
        if (name.isEmpty()) return
        if (name.equals(mc.player?.name?.string, ignoreCase = true)) return
        members.add(name)
    }

    private fun remove(rawName: String) {
        members.remove(clean(rawName))
    }
}
