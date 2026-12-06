#
# Copyright (C) 2025 The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

PRODUCT_PACKAGES_DEBUG += \
    InitialLauncherWidgetsRRO \
    LeftNavBarSysUiRRO \
    LeftNavBarWindowRRO

PRODUCT_COPY_FILES += \
    packages/services/Car/car_product/dewd/car_dewd_hardware.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/permissions/car_dewd_hardware.xml

# Product packages
PRODUCT_PACKAGES += \
    CarUpdatableDewdRRO

$(call inherit-product-if-exists, packages/apps/Car/References/scalable-ui/dewd_reference.mk)