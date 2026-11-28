package app.komorebi.core.data.db

/** Spec §6 enums; Room binds them to TEXT natively (Kotlin 2.x enum support). */
enum class ItemType { MANGA, ANIME }

enum class ItemStatus { NONE, PENDING, IN_PROGRESS, COMPLETED }

enum class CheckerState { OK, UNVERIFIED, DISABLED }
