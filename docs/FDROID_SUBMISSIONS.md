## F-Droid Submissions

After painstakingly creating my F-Droid recipe and setting up my Fastlane data, my submission was rejected on December 11, 2026. The reason cited was point 6 of the quality guidelines, which states that a project must be maintained for at least 6 months before it can be accepted.

[Link to the first merge request](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/61759)

But I wasn’t ready to give up. Wait 6 months? For a project that had already been in development locally, that felt like an eternity.

So, on December 17, just 6 days later, I submitted another merge request. This time, I saw a potential path to acceptance via point 6.1 of the quality guidelines, which allows for an exception based on evidence of a user base (though the specific requirements for this evidence aren't clearly defined).

I was rejected again, with the instruction to come back when the time is right.

[Link to the second merge request](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/62780)

After that, I made a different decision, one where my architecture proved to be really helpful, but I’ll cover that in another devlog.

Quick note to self: The command  `- apt-get install -y -t trixie openjdk-21-jdk-headless` needs to be removed from the F-Droid recipe, since F-Droid's Runner already has Java 21 pre-installed.

I’ve been looking at merge requests from F-Droid for quite some time now, and I’ve come across one in which a maintainer requires at least `10 stars` for a resubmission; I’ll be basing my resubmission on this very merge request.

[Merge Request](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/63297)
