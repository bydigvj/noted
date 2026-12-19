package com.briefradar.app.data.db

import androidx.room.TypeConverter

class Converters {
    @TypeConverter
    fun fromRawState(value: RawProcessState): String = value.name

    @TypeConverter
    fun toRawState(value: String): RawProcessState = RawProcessState.valueOf(value)

    @TypeConverter
    fun fromBucket(value: BriefBucket?): String? = value?.name

    @TypeConverter
    fun toBucket(value: String?): BriefBucket? = value?.let { BriefBucket.valueOf(it) }

    @TypeConverter
    fun fromStatus(value: BriefStatus): String = value.name

    @TypeConverter
    fun toStatus(value: String): BriefStatus = BriefStatus.valueOf(value)

    @TypeConverter
    fun fromTier(value: InferenceTier): String = value.name

    @TypeConverter
    fun toTier(value: String): InferenceTier = InferenceTier.valueOf(value)

    @TypeConverter
    fun fromContactTier(value: ContactTier): String = value.name

    @TypeConverter
    fun toContactTier(value: String): ContactTier =
        runCatching { ContactTier.valueOf(value) }.getOrDefault(ContactTier.NORMAL)
}
