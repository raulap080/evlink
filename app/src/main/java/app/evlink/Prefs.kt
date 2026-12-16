package app.evlink

import android.content.Context

/** Dades guardades al mòbil: quina moto, el VIN i si es manté la connexió automàtica. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("evlink", Context.MODE_PRIVATE)

    var address: String
        get() = sp.getString("address", "") ?: ""
        set(v) = sp.edit().putString("address", v).apply()

    var name: String
        get() = sp.getString("name", "") ?: ""
        set(v) = sp.edit().putString("name", v).apply()

    var vin: String
        get() = sp.getString("vin", "") ?: ""
        set(v) = sp.edit().putString("vin", v.trim().uppercase()).apply()

    var keepAlive: Boolean
        get() = sp.getBoolean("keepAlive", false)
        set(v) = sp.edit().putBoolean("keepAlive", v).apply()

    /** Km totals en el moment de posar el trip a zero (en dècimes de km; -1 = sense definir). */
    var tripRefTenths: Int
        get() = sp.getInt("tripRef", -1)
        set(v) = sp.edit().putInt("tripRef", v).apply()

    fun isConfigured(): Boolean = address.isNotBlank() && vin.length == 17
}
