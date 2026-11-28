# CommerceCore portfolio integration

[Portfolio entry JSON](portfolio-entry.json) contains the copy, tags, public URLs and a screenshot plan. Screenshot descriptions and alternative text are ready to use with matching images once captured.

1. Copy `portfolio-entry.json` into your portfolio app as `src/data/commercecore.json`.
2. In your projects module, import it with `import commerceCore from './data/commercecore.json'` if that module is directly under `src`. Adjust the relative path for other locations. Add `commerceCore` to the project data array, using `slug` as the React key.
3. Render `title` and `shortDescription` on the card. Use `description`, `highlights`, `architecture`, `deploymentStatus`, and `demoLimitations` on the detail view. Use `tags` as labels and link `githubUrl` and `liveUrl` as **Source code** and **Live storefront**.
4. Capture the public catalog and take authenticated screenshots in a disposable local environment with synthetic data. Exclude emails, addresses, tokens, and credentials from every image. Store the chosen images under `public/projects/commercecore/` and match them to `suggestedScreenshots` by `id`. Use the matching `alt` on each image and adjust it if the image content differs.
5. Run the portfolio's local preview and build. Check that the card and detail view render, the links open, images have alt text, and the demo limitations are visible.
