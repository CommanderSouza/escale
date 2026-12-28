package local.escale.integrations

/** The apps Escale talks to, each known by its package and the SHA-256 of its signing certificate. */
enum class CompanionApp(val packageName: String, internal val certificate: String) {
    Carnet("local.carnet.android", "8b3addcfadd92125434b77c8eaf610f6ab17ee66dc9432185bd4df1376634f28"),
    Tirelire("local.tirelire.android", "a7667c7ec0a4270c5fcdb37a668064c6492daff7f7309d07364b10377aa9c8a4"),
    Coffret("local.coffret.android", "1bec54047a640e79f553c4908170f35b55f94d12a632792a0529b271b40277e3"),
    Contacts("local.contacts.android", "37212ad688e4d3f7c6adcbf38986ad954eac12e0b85745c58ddc15177275daea"),
    Phone("local.phone.android", "11404ee08c9004191a48fbcdff7c491212447671963764bc3ef4b5e5557d6c35"),
    Messages("local.messages.android", "18ef9885553208fa2ab86093eec95167411d67d7d6ce2fa5256ea38f842019a5"),
    Courrier("local.courrier.android", "0cd26b2285e9c91786f230bca96190bfea93068eca436ee87f9a88f35f8731d0"),
    Gallery("local.gallery.android", "b3ba06a39dabe7b6c4bf2b3807afc7d9b42fee6a2a0951fb247e6c7cf0d887bf"),
    // The certificate of the release key, once there is one: until then only a debug Escale talks to Video
    Video("local.video.android", ""),
    Calendar("local.calendar.android", "4eafbb89f9fe32acd977628a426699355658525bd5faaee86bf50507baba594a"),
    Store("local.echoppe.android", "9b3f134ec51747b859588662b046cadf93cfb47d63f5d69c3e488955e3da2ede"),
    // The certificate of its release key goes here once there is one; until then only a debug Escale and a debug Documents know each other.
    Documents("local.documents.android", "0000000000000000000000000000000000000000000000000000000000000000"),
    // Filled in when its release key exists; until then only a debug Clock counts, for a debug Escale
    Clock("local.clock.android", "0000000000000000000000000000000000000000000000000000000000000000"),
    // The certificate of its release key goes here once there is one; until then only a debug Escale and a debug Recorder know each other.
    Recorder("local.recorder.android", "0000000000000000000000000000000000000000000000000000000000000000"),
    Navette("local.navette.android", "08cf75d5cdfb5f98eef702a04716373dfd85795141d21fd5cf54349944d49e8b"),
    // Not signed yet: zeros match no app, so a release leaves Music out until its key's SHA-256 stands here
    Music("local.music.android", "0000000000000000000000000000000000000000000000000000000000000000"),
    Keyboard("local.keyboard.android", "142e9d13e87775e3ea5aee6280c4afabd2a667468e739973a9a6b9c15f36969b"),
    // Not signed yet: with no real certificate here, only a debug Escale finds it (docs/handoff-calculator.md).
    Calculator("local.calculator.android", "0000000000000000000000000000000000000000000000000000000000000000"),
    // TODO: the certificate of Weather's release key, which is made on Ricardo's machine; until then only debug builds talk to it.
    Weather("local.weather.android", "0000000000000000000000000000000000000000000000000000000000000000"),
}
