# GT Gallery

A proposed offline photo gallery for Huawei Watch GT 7 Pro and an Android companion app. The user selects photos on the phone and keeps a local copy on the watch for viewing without a connection.

## Android companion

- Select images through the system picker, preview the queue and set the transfer order.
- Respect EXIF orientation, preserve aspect ratios and leave the originals untouched.
- Prepare a JPEG up to 466 × 466 pixels and a separate thumbnail up to 144 × 144 pixels. Strip location data, file names and other source metadata.
- Show progress, allow cancellation and retry interrupted transfers without duplicating photos.

## Watch app

- Provide a receive screen and a scrolling thumbnail grid.
- Fit each image inside the circular screen and support horizontal swipes between photos.
- Keep the gallery available after restart. Allow deletion from the watch or by an explicit request from the phone.

## Transfer protocol

Use Huawei Wear Engine over the existing pairing. Negotiate the protocol version and query the stored photo IDs before retrying a batch.

For each photo, send the metadata, display JPEG and thumbnail in sequence. Check the sizes and SHA-256 digests of both files before publishing the entry. The phone marks a photo as stored only after the watch confirms the write.

## First device test

Transfer one photo and its thumbnail, disconnect the phone and reopen the gallery after a watch restart. Interrupt a replacement and verify that the previous photo remains readable.
