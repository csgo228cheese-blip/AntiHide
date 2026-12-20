package dev.serverdev.antiscope.probe.pack;

import java.util.List;

/**
 * The part of the probe pack that makes it invisible: every language gets empty translations for
 * the resource-pack notifications, and the system toast sprite is replaced with a fully
 * transparent image. Without this the player sees a plaque in the top-right corner when a pack
 * loads or fails, which would reveal the check.
 */
public final class ToastSilencer {

    private ToastSilencer() {
    }

    /** Languages shipped by the 1.21.11 client assets index. */
    public static final List<String> LANGUAGES = List.of(
            "af_za", "ar_sa", "ast_es", "az_az", "ba_ru", "bar", "be_by", "be_latn", "bg_bg", "br_fr",
            "brb", "bs_ba", "ca_es", "cbk_zam", "cs_cz", "cv_cu", "cy_gb", "da_dk", "de_at", "de_ch",
            "de_de", "el_gr", "en_au", "en_ca", "en_gb", "en_nz", "en_pt", "en_ud", "en_us", "enp",
            "enws", "eo_uy", "es_ar", "es_cl", "es_ec", "es_es", "es_mx", "es_uy", "es_ve", "esan",
            "et_ee", "eu_es", "fa_ir", "fi_fi", "fil_ph", "fo_fo", "fr_ca", "fr_ch", "fr_fr", "fra_de",
            "fur_it", "fy_nl", "ga_ie", "gd_gb", "gl_es", "go_fr", "got_de", "hal_ua", "haw_us", "he_il",
            "hi_in", "hn_no", "hr_hr", "hu_hu", "hy_am", "id_id", "ig_ng", "io_en", "is_is", "isv",
            "it_it", "ja_jp", "jbo_en", "jv_id", "ka_ge", "kk_kz", "kn_in", "ko_kr", "ksh", "kw_gb",
            "ky_kg", "la_la", "lb_lu", "li_li", "lmo", "lo_la", "lol_us", "lt_lt", "lv_lv", "lzh",
            "mk_mk", "mn_mn", "ms_my", "mt_mt", "nah", "nds_de", "nl_be", "nl_nl", "nn_no", "no_no",
            "oc_fr", "ovd", "pl_pl", "pls", "pt_br", "pt_pt", "qcb_es", "qid", "qya_aa", "ro_ro",
            "rpr", "ru_ru", "ry_ua", "sah_sah", "se_no", "sk_sk", "sl_si", "so_so", "sq_al", "sr_cs",
            "sr_sp", "sv_se", "sxu", "szl", "ta_in", "th_th", "tl_ph", "tlh_aa", "tok", "tr_tr",
            "tt_ru", "tzo_mx", "uk_ua", "uz_uz", "val_es", "vec_it", "vi_vn", "vp_vl", "vro", "yi_de",
            "yo_ng", "zh_cn", "zh_hk", "zh_tw", "zlm_arab");

    /** Translation keys the client uses for resource-pack notifications. Every one is blanked. */
    public static final List<String> TOAST_KEYS = List.of(
            "resourcePack.load_fail",
            "resourcePack.runtime_failure",
            "resourcePack.fail",
            "resourcepack.question",
            "resourcepack.downloading",
            "resourcepack.progress",
            "resourcepack.requesting",
            "download.pack.failed",
            "download.pack.progress.bytes",
            "download.pack.progress.percent",
            "download.pack.title",
            "pack.nameAndSource",
            "pack.source.server",
            "mco.download.resourcePack.fail");
}