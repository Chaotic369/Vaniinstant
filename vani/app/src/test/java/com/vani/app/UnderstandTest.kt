package com.vani.app

import com.vani.app.assistant.IntentMatcher
import com.vani.app.assistant.LocalIntent
import com.vani.app.assistant.Understand
import com.vani.app.data.AppDef
import com.vani.app.data.ContactAlias
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hindi / Hinglish / grammar-slip commands, short-term follow-ups, and ordinary sentences that must stay untouched. */
class UnderstandTest {
    private val apps = listOf(AppDef("com.android.chrome", "Chrome"), AppDef("com.whatsapp", "WhatsApp"), AppDef("com.google.android.youtube", "YouTube"),
        AppDef("com.google.android.gm", "Gmail"), AppDef("com.android.camera", "Camera"), AppDef("com.google.android.apps.photos", "Photos"))
    private val aliases = listOf(ContactAlias("mom", "Mom", "9876543210"), ContactAlias("dad", "Dad", "9123456789"))
    private val m = IntentMatcher(apps, emptyList(), aliases)

    private fun sum(i: LocalIntent): String = when (i) {
        is LocalIntent.Control -> i.tool + "|" + i.args.entries.joinToString(",") { "${it.key}=${it.value}" }
        is LocalIntent.OpenApp -> "open:" + i.app.label
        is LocalIntent.CallContact -> "call:" + i.alias.contactName
        is LocalIntent.Message -> "msg:" + i.rest
        is LocalIntent.SendMedia -> "media:" + i.kind + ":" + i.rest
        is LocalIntent.None -> "none"
        else -> i.javaClass.simpleName
    }

    private val cases = listOf(
        "chrome kholo => open:Chrome",
        "whatsapp khol do => open:WhatsApp",
        "mujhe youtube kholna hai => open:YouTube",
        "gmail open karo => open:Gmail",
        "open karo chrome => open:Chrome",
        "please can you opening chrome => open:Chrome",
        "i want to open whatsapp => open:WhatsApp",
        "vatsapp kholo => open:WhatsApp",
        "क्रोम खोलो => open:Chrome",
        "यूट्यूब खोलो => open:YouTube",
        "camera chalao => launch_app*",
        "awaaz badhao => system_action|key=volume,value=music:up",
        "awaaz kam karo => system_action|key=volume,value=music:down",
        "volume thoda kam kar do => system_action|key=volume,value=music:down",
        "volume zyada karo bhai => system_action|key=volume,value=music:up",
        "awaaz bahut kam hai => system_action|key=volume,value=music:up",
        "awaaz bahut tez hai => system_action|key=volume,value=music:down",
        "volume is too low => system_action|key=volume,value=music:up",
        "volume is too high => system_action|key=volume,value=music:down",
        "make the volume more high => system_action|key=volume,value=music:up",
        "volume pachas karo => system_action|key=volume,value=music:50%",
        "awaaz 30 percent karo => system_action|key=volume,value=music:30%",
        "volume full karo => system_action|key=volume,value=music:max",
        "awaaz band karo => system_action|key=mute,value=on",
        "आवाज़ बढ़ाओ => system_action|key=volume,value=music:up",
        "आवाज़ कम करो => system_action|key=volume,value=music:down",
        "sunai nahi de raha => system_action|key=volume,value=music:up",
        "volume kam mat karo => none",
        "i cant hear anything => system_action|key=volume,value=music:up",
        "roshni badhao => system_action|key=brightness,value=up",
        "brightness kam karo => system_action|key=brightness,value=down",
        "brightness 70 karo => system_action|key=brightness,value=70",
        "bahut andhera hai => system_action|key=flashlight,value=on",
        "screen bahut dark hai => system_action|key=brightness,value=up",
        "aankhen chubh rahi hai => system_action|key=brightness,value=down",
        "wifi band karo => system_action|key=wifi,value=off",
        "wifi of karo => system_action|key=wifi,value=off",
        "turn of wifi => system_action|key=wifi,value=off",
        "wifi on kar do => system_action|key=wifi,value=on",
        "bluetooth chalu karo => system_action|key=bluetooth,value=on",
        "torch jalao => system_action|key=flashlight,value=on",
        "torch band karo => system_action|key=flashlight,value=off",
        "tochi chalao => system_action|key=flashlight,value=on",
        "flight mode on karo => system_action|key=airplane,value=on",
        "hotspot chalu kar do => system_action|key=hotspot,value=on",
        "vai fai band kar do => system_action|key=wifi,value=off",
        "वाईफाई बंद करो => system_action|key=wifi,value=off",
        "टॉर्च चालू करो => system_action|key=flashlight,value=on",
        "disturb mat karo => system_action|key=dnd,value=on",
        "wifi on hai kya => system_action|key=wifi_state*",
        "kitne baje hain => system_action|key=time*",
        "abhi time kya hua hai => system_action|key=time*",
        "battery kitni hai => system_action|key=battery*",
        "aaj ki date kya hai => system_action|key=date*",
        "aaj kaun sa din hai => system_action|key=date*",
        "subah 7 baje alarm lagao => system_action|key=alarm,value=07:00",
        "shaam 6 baje ka alarm laga do => system_action|key=alarm,value=18:00",
        "saade saat baje alarm lagao => system_action|key=alarm*",
        "10 minute ka timer lagao => system_action|key=timer,value=600*",
        "ek ghante ka timer lagao => system_action|key=timer,value=3600*",
        "alarm band karo => system_action|key=dismiss_alarm*",
        "wapas jao => global_action|action=back*",
        "screenshot lo => global_action|action=screenshot*",
        "screen lock karo => global_action|action=lock_screen*",
        "neeche scroll karo => scroll|direction=down",
        "upar scroll karo => scroll|direction=up",
        "agla gana => system_action|key=media,value=next*",
        "gana band karo => system_action|key=media,value=pause*",
        "gana chalu karo => system_action|key=media,value=play*",
        "ek photo kheencho => system_action|key=camera,value=still",
        "selfie lo => system_action|key=camera,value=selfie",
        "mom ko call karo => call:Mom",
        "mom ko phone lagao => call:Mom",
        "dad se baat karao => call:Dad",
        "call lagao mom ko => call:Mom",
        "mom ko message karo hello kaise ho => msg:mom hello kaise ho",
        "mom ko hello bhejo => msg:mom hello",
        "mom ko bolo ki main late aaunga => msg:mom main late aaunga",
        "tell mom that i am late => msg:mom i am late",
        "mom ko photo bhejo => media:photo:mom",
        "cats youtube pe search karo => open_url*",
        "pizza recipe search karo => web_search|query=pizza recipe",
        "what is the capital of france => none",
        "tell me a joke => none",
        "open chrome and search cats => none",
        "wifi band mat karo => none",
        "mom ko call karo aur message bhi karo => none",
        "कल मौसम कैसा रहेगा => none",
        "chrome ko open kar do => open:Chrome",
        "kholo chrome => open:Chrome",
        "youtube kholiye => open:YouTube",
        "open the whatsapp please => open:WhatsApp",
        "wifi ko band kar do => system_action|key=wifi,value=off",
        "bluetooth ko on karo => system_action|key=bluetooth,value=on",
        "torch on kar de => system_action|key=flashlight,value=on",
        "flashlight ko chalu karo => system_action|key=flashlight,value=on",
        "volume ko thoda sa badha do => system_action|key=volume,value=music:up",
        "awaaz thodi tez kar do => system_action|key=volume,value=music:up",
        "sound little low karo => system_action|key=volume,value=music:down",
        "turn the volume down please => system_action|key=volume,value=music:down",
        "increase the sound => system_action|key=volume,value=music:up",
        "roshni kam kar do => system_action|key=brightness,value=down",
        "brightness zyada karo => system_action|key=brightness,value=up",
        "screen ki brightness badha do => system_action|key=brightness,value=up",
        "mere phone ka volume badhao => system_action|key=volume,value=music:up",
        "volyum badhao => system_action|key=volume,value=music:up",
        "vollume kam karo => system_action|key=volume,value=music:down",
        "brigtness badhao => system_action|key=brightness,value=up",
        "blutooth band karo => system_action|key=bluetooth,value=off",
        "meeting me hoon => system_action|key=ringer,value=vibrate",
        "i am in a meeting => system_action|key=ringer,value=vibrate",
        "phone silent kar do => system_action|key=ringer,value=silent",
        "ringtone band karo => system_action|key=ringer,value=silent",
        "phone ko vibrate par karo => system_action|key=ringer,value=vibrate",
        "battery bahut jaldi khatam ho rahi hai => system_action|key=battery_saver,value=on",
        "internet nahi chal raha => open_settings|page=internet*",
        "storage kitna bacha hai => system_action|key=storage*",
        "kya time hua => system_action|key=time*",
        "samay kya hai => system_action|key=time*",
        "tell me the time => system_action|key=time*",
        "mujhe 6 baje jaga dena => system_action|key=alarm,value=06:00",
        "raat 11 baje alarm lagao => system_action|key=alarm,value=23:00",
        "paune aath baje alarm lagao => system_action|key=alarm*",
        "5 minute ka timer => system_action|key=timer,value=300*",
        "timer band karo => system_action|key=dismiss_timer*",
        "speaker on karo => speaker|on=true",
        "speaker band karo => speaker|on=false",
        "call kaato => end_call*",
        "phone uthao => answer_call*",
        "missed call dikhao => call_log|kind=missed*",
        "kisne call kiya => call_log|kind=missed*",
        "mere messages padho => read_sms*",
        "notification dikhao => global_action|action=notifications*",
        "notification saaf karo => system_action|key=clear_notifications*",
        "notification padho => read_notifications*",
        "wifi settings kholo => open_settings|page=wifi*",
        "settings kholo => open_settings|page=settings*",
        "bluetooth on hai kya => system_action|key=bluetooth_state*",
        "dark mode on karo => system_action|key=dark_mode,value=on",
        "ghar jao => global_action|action=home*",
        "home par jao => global_action|action=home*",
        "send button dabao => tap_element|query=send button",
        "neeche jao => scroll|direction=down",
        "maps pe delhi ka rasta batao => open_url*",
        "amazon pe shoes search karo => open_url*",
        "kal subah 9 baje doctor ke paas jana hai yaad dilana => remind_me*",
        "5 minute baad chai banane ko yaad dilana => remind_me*",
        "remind me at 5 pm to call mom => remind_me*",
        "mom ko whatsapp pe hi bhejo => msg:mom hi",
        "meri mummy ko call karo => none",
        "the weather is nice today => none",
        "kal mausam kaisa rahega => none",
        "mujhe bhook lagi hai => none",
        "volume ke baare mein batao => none",
        "wifi kya hota hai => none",
        "call karo => none",
        "kholo => none",
        "band karo => none",
        "bhai kya haal hai => none",
        "aaj kya khaana banau => none",
        "open => none",
        "mom ko => none"
    )

    private val plain = listOf(
        "what is the weather like in mumbai tomorrow",
        "tell me about the history of india",
        "who won the match yesterday",
        "how do i bake a chocolate cake",
        "write a poem about the sea",
        "translate good morning into french",
        "what is the capital of australia",
        "play despacito",
        "i am going to the market",
        "the volume of a sphere is four thirds pi r cubed",
        "call me later",
        "can you explain how wifi works",
        "my battery is very important to me",
        "the screen is a big part of the phone",
        "mujhe bhook lagi hai",
        "aaj mausam bahut accha hai",
        "kal main delhi ja raha hoon",
        "ye kya hai",
        "tum kaisi ho",
        "mera naam rahul hai",
        "sab theek hai bhai",
        "kitne log aaye the",
        "ghar ka kaam khatam ho gaya",
        "mujhe ek kahani sunao",
        "bachpan ki yaad aati hai",
        "what time does the train leave",
        "open source software is great",
        "the alarm clock was broken",
        "turn the page",
        "set the table for dinner",
        "please help me with my homework",
        "send my regards to your family",
        "search engines are useful",
        "brightness of the sun is huge",
        "left and right are directions",
        "good morning vani",
        "thank you very much",
        "hello how are you"
    )

    @Test fun vocabularyHasNoConflictingSpellings() { assertTrue(Understand.lexConflicts.toString(), Understand.lexConflicts.isEmpty()) }

    @Test fun hindiHinglishAndSlipCommandsResolve() {
        val bad = ArrayList<String>()
        for (l in cases) {
            val (u, exp) = l.split(" => ").let { it[0] to it[1].trim() }
            Understand.forget()
            val r = sum(m.match(u))
            if (!(r == exp || (exp.endsWith("*") && r.startsWith(exp.dropLast(1))))) bad += "'$u' got $r expected $exp"
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun ordinarySentencesAreNeverRewrittenIntoCommands() {
        val fp = plain.filter { Understand.forget(); Understand.rewrite(it) != null }
        assertTrue(fp.toString(), fp.isEmpty())
    }

    @Test fun followUpsUseWhatJustRan() {
        Understand.forget()
        Understand.observe("system_action", mapOf("key" to "volume", "value" to "music:up"))
        assertEquals("system_action|key=volume,value=music:up", sum(m.match("aur badhao")))
        assertEquals("system_action|key=volume,value=music:down", sum(m.match("aur kam")))
        assertEquals("system_action|key=volume,value=music:down", sum(m.match("undo")))
        assertEquals("none", sum(m.match("aur")))
        Understand.observe("system_action", mapOf("key" to "wifi", "value" to "off"))
        assertEquals("system_action|key=wifi,value=on", sum(m.match("wapas kar do")))
        Understand.forget()
        assertEquals("none", sum(m.match("isko band karo")))
    }

    @Test fun negationAndTwoPartRequestsAreLeftToTheAi() {
        assertNull(Understand.rewrite("volume kam mat karo"))
        assertNull(Understand.rewrite("wifi band mat karo"))
        assertNull(Understand.rewrite("open chrome and search cats"))
    }

    @Test fun devanagariIsSpelledOut() {
        assertEquals("open chrome", Understand.rewrite("क्रोम खोलो"))
    }
}
