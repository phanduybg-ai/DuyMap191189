package com.vn2000.survey.map

import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex

object CustomTileSources {
    val GOOGLE_SATELLITE_HD: OnlineTileSourceBase = object : OnlineTileSourceBase(
        "GoogleSatelliteHD",
        0,
        21,
        512,
        ".jpg",
        arrayOf(
            "https://mt0.google.com/vt/lyrs=s&scale=2&hl=vi",
            "https://mt1.google.com/vt/lyrs=s&scale=2&hl=vi",
            "https://mt2.google.com/vt/lyrs=s&scale=2&hl=vi",
            "https://mt3.google.com/vt/lyrs=s&scale=2&hl=vi"
        )
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            val z = MapTileIndex.getZoom(pMapTileIndex)
            return "$baseUrl&x=$x&y=$y&z=$z"
        }
    }

    val GOOGLE_HYBRID_HD: OnlineTileSourceBase = object : OnlineTileSourceBase(
        "GoogleHybridHD",
        0,
        21,
        512,
        ".jpg",
        arrayOf(
            "https://mt0.google.com/vt/lyrs=y&scale=2&hl=vi",
            "https://mt1.google.com/vt/lyrs=y&scale=2&hl=vi",
            "https://mt2.google.com/vt/lyrs=y&scale=2&hl=vi",
            "https://mt3.google.com/vt/lyrs=y&scale=2&hl=vi"
        )
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            val z = MapTileIndex.getZoom(pMapTileIndex)
            return "$baseUrl&x=$x&y=$y&z=$z"
        }
    }

    val ESRI_WORLD_IMAGERY: OnlineTileSourceBase = object : OnlineTileSourceBase(
        "EsriWorldImagery",
        0,
        19,
        256,
        ".jpg",
        arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/")
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            val z = MapTileIndex.getZoom(pMapTileIndex)
            return "$baseUrl$z/$y/$x"
        }
    }

    val ESRI_HILLSHADE_3D: OnlineTileSourceBase = object : OnlineTileSourceBase(
        "EsriHillshade3D",
        0,
        16,
        256,
        ".jpg",
        arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/Elevation/World_Hillshade/MapServer/tile/")
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            val z = MapTileIndex.getZoom(pMapTileIndex)
            return "$baseUrl$z/$y/$x"
        }
    }

    val GOOGLE_TERRAIN: OnlineTileSourceBase = object : OnlineTileSourceBase(
        "GoogleTerrain",
        0,
        16,
        256,
        ".jpg",
        arrayOf(
            "https://mt0.google.com/vt/lyrs=p&hl=vi",
            "https://mt1.google.com/vt/lyrs=p&hl=vi",
            "https://mt2.google.com/vt/lyrs=p&hl=vi",
            "https://mt3.google.com/vt/lyrs=p&hl=vi"
        )
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            val z = MapTileIndex.getZoom(pMapTileIndex)
            return "$baseUrl&x=$x&y=$y&z=$z"
        }
    }

    val OPEN_TOPO_MAP: OnlineTileSourceBase = object : OnlineTileSourceBase(
        "OpenTopoMap",
        0,
        17,
        256,
        ".png",
        arrayOf(
            "https://a.tile.opentopomap.org/",
            "https://b.tile.opentopomap.org/",
            "https://c.tile.opentopomap.org/"
        )
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            val z = MapTileIndex.getZoom(pMapTileIndex)
            return "$baseUrl$z/$x/$y.png"
        }
    }

    val GOOGLE_ROAD: OnlineTileSourceBase = object : OnlineTileSourceBase(
        "GoogleRoad",
        0,
        21,
        256,
        ".png",
        arrayOf(
            "https://mt0.google.com/vt/lyrs=m&hl=vi",
            "https://mt1.google.com/vt/lyrs=m&hl=vi",
            "https://mt2.google.com/vt/lyrs=m&hl=vi",
            "https://mt3.google.com/vt/lyrs=m&hl=vi"
        )
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            val z = MapTileIndex.getZoom(pMapTileIndex)
            return "$baseUrl&x=$x&y=$y&z=$z"
        }
    }

    val NAMES = arrayOf(
        "Google Vệ tinh Siêu nét (HD Satellite)",
        "Google Vệ tinh + Nhãn Siêu nét (HD Hybrid)",
        "Esri Vệ tinh (World Imagery)",
        "Google Địa hình + Đồng mức (Terrain)",
        "OpenTopoMap (Bản đồ Đồng mức chi tiết)",
        "Google Đường bộ (Road)",
        "OpenStreetMap (OSM)"
    )

    val CONTOUR_OVERLAY_NAMES = arrayOf(
        "OpenTopoMap (Đồng mức chi tiết)",
        "Google Địa hình (Đồng mức + Nhãn VN)",
        "Esri Đổ bóng địa hình 3D (Hillshade)"
    )

    fun byIndex(index: Int): ITileSource = when (index) {
        0 -> GOOGLE_SATELLITE_HD
        1 -> GOOGLE_HYBRID_HD
        2 -> ESRI_WORLD_IMAGERY
        3 -> GOOGLE_TERRAIN
        4 -> OPEN_TOPO_MAP
        5 -> GOOGLE_ROAD
        else -> TileSourceFactory.MAPNIK
    }

    fun contourSourceByIndex(index: Int): ITileSource = when (index) {
        1 -> GOOGLE_TERRAIN
        2 -> ESRI_HILLSHADE_3D
        else -> OPEN_TOPO_MAP
    }
}
