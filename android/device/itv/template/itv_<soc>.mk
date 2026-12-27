# ITV OS product makefile — {{VENDOR}} {{SOC}}
$(call inherit-product, device/itv/common/itv_common.mk)
$(call inherit-product, device/itv/{{VENDOR_LOWER}}/{{SOC}}/device.mk)

PRODUCT_NAME := itv_{{SOC}}
PRODUCT_DEVICE := itv_{{SOC}}
PRODUCT_BRAND := ITV
PRODUCT_MODEL := ITV Box ({{SOC}})
PRODUCT_MANUFACTURER := ITV
PRODUCT_LOCALES := zh_CN,en_US
PRODUCT_PROPERTY_OVERRIDES += ro.itv.soc={{SOC}}
PRODUCT_PROPERTY_OVERRIDES += ro.itv.vendor={{VENDOR}}
PRODUCT_PROPERTY_OVERRIDES += ro.itv.tier={{TIER}}
