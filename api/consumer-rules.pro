# Android Solid Services — api consumer R8/ProGuard rules.
# Packaged into the AAR (consumerKeepRules) and merged into a consuming app's R8 run.
# The library is not minified itself, so anything a consumer needs must live here.
#
# No rule is necessary: nothing in this module is found by its name at run time. The rules for the
# resource types and for the models that cross a process border are in the module Shared.
