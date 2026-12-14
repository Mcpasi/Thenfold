## Current status of the F-Droid submission

I submitted Thenfold to F-Droid on `2026-12-11`. A response from the maintainer, Licaon_Kter, followed shortly thereafter; my merge request was closed with a reference to point 6 of the quality guidelines. Additionally, my separate build pipeline was flagged as an issue. I will not be adjusting this for the time being, as F-Droid’s documentation states that the platform can generate its own signing key to sign my unsigned APK.

[Link to the merge request](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/61759)

I will not submit Thenfold to F-Droid again before `March 2027` at the earliest.

Edit: F-Droid has expanded point 6 of its quality guidelines; previously, 3 months of public development were sufficient, but now 6 months are required.

In this regard, Thenfold could not be resubmitted until `June 2027`, unless a verifiable user base can be demonstrated.

## Thenfold Backup Data Repair

Thenfold can now detect and repair corrupted data entries within your backups during the export process. While it may not always be possible to fix everything, Thenfold will provide feedback if an item cannot be repaired.

The decision to implement this feature was incredibly important to me. After all, what happens to your data if it becomes corrupted and can no longer be exported? All your thoughts, memories, reflections, and images could be lost forever. While I cannot guarantee that Thenfold will always be able to recover corrupted data, I can promise that I will continue to work on this feature to ensure that as much of your content as possible is preserved.

Thenfold is an application designed to be a space where people feel at ease.

## APK Verification

Only download official APKs from GitHub. Verify the SHA values for the respective versions listed below, and also check the commit associated with the artifact. This section will be updated once F-Droid artifacts become available.

**0.0.11-alpha.1**

`sha256:1cba411608bece796306787e115532bd3585929d3a2579bb5e78e5b348ca5612`

`commit: 45f37a06f34b9da5845563229eebfc62a85ce161`

**0.0.10-alpha.1:**

`sha256: 97531af316ad0423a14d0ca8b7a0d25c36b9e16e4031861124015ef4cccec5a1`

`commit: 5ae3061f6117e67201a26062f5372b48d2cf3443`

**0.0.9-alpha.1:**

`sha256: 160dbcbf0ba74713ebddb8fab0590232f975d9dc61f738fac28c0f509562f3b9`

`commit: 6646e594db908269d3da0a310e01d072be69ffa0`
