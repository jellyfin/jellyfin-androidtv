package org.jellyfin.androidtv.util

import android.content.Context
import android.text.format.DateFormat
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@JvmOverloads
fun Context.getDateFormatter(
	style: FormatStyle = FormatStyle.SHORT
): DateTimeFormatter = DateTimeFormatter
	.ofLocalizedDateTime(style)
	.withLocale(resources.configuration.locales[0])

@JvmOverloads
fun Context.getTimeFormatter(
	style: FormatStyle = FormatStyle.SHORT
): DateTimeFormatter {
	val locale = resources.configuration.locales[0]
	if (style != FormatStyle.SHORT) return DateTimeFormatter.ofLocalizedTime(style).withLocale(locale)

	val skeleton = if (DateFormat.is24HourFormat(this)) "Hm" else "hm"
	return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
}
