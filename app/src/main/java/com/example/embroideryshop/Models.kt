package com.example.embroideryshop

data class Design(
    val name: String,
    val path: String,          // relative path shown to the user, e.g. "Floral/101.png"
    val uri: String,           // content:// uri of the image on the pendrive
    val dstUri: String?,       // content:// uri of the matching .dst (null if none)
    val emb: FloatArray?       // image signature used for search
)

data class DstInfo(val stitches: Int, val colors: Int)

data class Order(
    val id: Long,
    val customer: String,
    val received: String,      // yyyy-MM-dd
    val delivery: String,      // yyyy-MM-dd
    val design: String,
    val folder: String,
    val stitches: Int,
    val colors: Int,
    val price: Double?
)

data class Settings(
    val rate: Double = 1.0,    // per 1,000 stitches
    val color: Double = 2.0,   // per thread colour
    val setup: Double = 50.0,  // base setup fee
    val cur: String = "₹",
    val folderUri: String? = null
)