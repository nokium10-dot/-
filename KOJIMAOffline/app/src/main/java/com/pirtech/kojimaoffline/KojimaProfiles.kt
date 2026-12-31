package com.pirtech.kojimaoffline

/**
 * Known KOJIMA product identifiers gathered from the public product catalogue
 * and KOJIMA HOME compatibility listing. This catalogue is for recognition,
 * not a claim that every model exposes a local control API.
 */
data class KojimaProfile(
    val model: String,
    val category: String,
    val transport: String,
    val capabilities: String
)

object KojimaProfiles {
    val all = listOf(
        KojimaProfile("KOJIMA-SS-Wi-Fi-EU", "Умная розетка", "Wi-Fi", "Включение · мониторинг энергии (если открыт локальный API)"),
        KojimaProfile("KOJIMA-SS-Wi-Fi-EU-LITE", "Умная розетка", "Wi-Fi", "Включение/выключение"),
        KojimaProfile("KOJIMA-PS-WI-FI-EU", "Сетевой фильтр", "Wi-Fi", "Управление каналами (если поддерживается прошивкой)"),
        KojimaProfile("KOJIMA-SR-WI-FI-EU", "Умное реле", "Wi-Fi", "Реле · мониторинг энергии"),
        KojimaProfile("KOJIMA-SR-II-WI-FI-EU", "Умное реле", "Wi-Fi + 433 МГц", "Реле · радиоуправление"),
        KojimaProfile("KOJIMA-SR-WI-FI-RF-EU", "Умное реле", "Wi-Fi + 433 МГц", "Реле · радиоуправление"),
        KojimaProfile("E27-RGB-WW-CW-10W", "Лампа", "Wi-Fi", "Вкл/выкл · яркость · RGB · цветовая температура"),
        KojimaProfile("E27-RGB-WW-CW-15W", "Лампа", "Wi-Fi", "Вкл/выкл · яркость · RGB · цветовая температура"),
        KojimaProfile("GU10-RGB-WW-CW-5W", "Лампа", "Wi-Fi", "Вкл/выкл · яркость · RGB · цветовая температура"),
        KojimaProfile("E14-RGB-WW-CW-5W", "Лампа", "Wi-Fi", "Вкл/выкл · яркость · RGB · цветовая температура"),
        KojimaProfile("RGB-LED-5M-CW-WW-STRIP", "Светодиодная лента", "Wi-Fi", "Яркость · RGB · цветовая температура"),
        KojimaProfile("RGBIC-LED-5M-CW-WW-STRIP", "Адресная лента", "Wi-Fi", "Эффекты · RGBIC (если локальный API открыт)"),
        KojimaProfile("SL-RGB-WW-CW-24W", "Светильник", "Wi-Fi", "Яркость · RGB · цветовая температура"),
        KojimaProfile("SL-RGB-WW-CW-RC-24W", "Светильник", "Wi-Fi + пульт", "Яркость · RGB · цветовая температура"),
        KojimaProfile("STL-RGB-WW-CW-6W", "Светильник", "Wi-Fi", "Яркость · RGB · цветовая температура"),
        KojimaProfile("KOJIMA-SMART-THS-USB", "Датчик температуры и влажности", "Wi-Fi", "Температура · влажность"),
        KojimaProfile("KOJIMA-SMART-THS", "Датчик температуры и влажности", "Wi-Fi", "Температура · влажность"),
        KojimaProfile("KOJIMA-SSC-3MP-2K", "Камера", "Wi-Fi", "Видео/события — только при наличии локального API"),
        KojimaProfile("KOJIMA-SSC-2MP-HD", "Камера", "Wi-Fi", "Видео/события — только при наличии локального API"),
        KojimaProfile("KOJIMA-SSC-4MP-2K-5G", "Камера", "Wi-Fi 2.4/5 ГГц", "Видео/события — только при наличии локального API"),
        KojimaProfile("SNL-RGB-WW-CW-3W", "Ночник", "Wi-Fi", "Яркость · RGB · цветовая температура")
    )

    fun find(value: String): KojimaProfile? =
        all.firstOrNull { value.contains(it.model, ignoreCase = true) }

    fun classify(value: String): String? = find(value)?.category
}
