package com.yakov103.mivu.ui.settings

import com.yakov103.mivu.TestResources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MivuInviteTest {
    @Test fun inviteIsOneStringWithThePitchAndThePlayLink() = assertEquals(
        "I've been logging my meals with Mivu: just snap a photo and it does the counting. Try it: " +
            "https://play.google.com/store/apps/details?id=com.yakov103.mivu&referrer=utm_source%3Dshare", MivuInvite.text(TestResources.english))

    @Test fun inviteMakesNoPromiseAboutPrice() {
        for (word in listOf("free", "no in-app", "forever")) assertFalse(word, MivuInvite.text(TestResources.english).contains(word, ignoreCase = true))
    }
}
