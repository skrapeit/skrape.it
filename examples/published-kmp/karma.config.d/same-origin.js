// Serve the test resource from the browser runner itself, without injecting it as a script.
config.files.push({ pattern: "kotlin/same-origin.html", included: false, served: true, watched: false })
