package studio.seeapps.home

object SeeClapPackages {
    const val PKG = "com.seeappsstudio.seeclap"
    const val PKG_AMAZON = "com.codingbyjerez.seeclap"
    fun isSeeClap(pkg: String) = pkg == PKG || pkg == PKG_AMAZON
}
