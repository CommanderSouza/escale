package local.escale.integrations

/** The apps Escale talks to, each known by its package and the SHA-256 of its signing certificate. */
enum class CompanionApp(val packageName: String, internal val certificate: String) {
    Carnet("local.carnet.android", "8b3addcfadd92125434b77c8eaf610f6ab17ee66dc9432185bd4df1376634f28"),
    Tirelire("local.tirelire.android", "a7667c7ec0a4270c5fcdb37a668064c6492daff7f7309d07364b10377aa9c8a4"),
    Navette("local.navette.android", "08cf75d5cdfb5f98eef702a04716373dfd85795141d21fd5cf54349944d49e8b"),
}
