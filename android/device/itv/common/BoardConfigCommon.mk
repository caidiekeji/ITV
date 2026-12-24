# Shared ITV board config (all SoCs). No SoC names here.
TARGET_USES_ITV := true
PRODUCT_PACKAGE_OVERLAYS += device/itv/common/overlays
BOARD_SEPOLICY_DIRS += device/itv/common/sepolicy
