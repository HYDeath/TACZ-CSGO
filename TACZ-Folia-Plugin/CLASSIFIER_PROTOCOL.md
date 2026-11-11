# Gun Classifier Protocol v1

A provider supplies `GunDamageClassifier` and returns exactly one verdict per Bukkit damage event:

- `GUN`: provider positively identifies a supported gun hit and has validated attribution.
- `NOT_GUN`: provider positively identifies another damage source.
- `UNKNOWN`: missing metadata, unsupported implementation, ambiguous attribution, or provider failure.

Consumers apply protection only for `GUN`. Providers must not mutate or cancel the event, perform blocking I/O, schedule work, or access entities outside their owning Folia region.

The built-in `paper-tacz-standard` provider reads the Paper event `DamageType` and recognizes exactly:

- `tacz:bullet`
- `tacz:bullet_ignore_armor`
- `tacz:bullet_void`
- `tacz:bullet_void_ignore_armor`

It uses no TACZ binary, NMS, or reflection dependency. A readable nonmatching key is `NOT_GUN`; missing metadata or an API failure is `UNKNOWN`. Future external registration should use Bukkit `ServicesManager` with priority and provider capability/version metadata.
