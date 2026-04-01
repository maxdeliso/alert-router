## Alert Router

This repo implements a didactic in memory alert router API in Java.

### Building

    docker build -t alert-router .

### Running

    docker run -p 8080:8080 alert-router

### Design Ideas

The implementation hinges on this atomic compare and swap idea wherein each transaction sees a consistent snapshot, and concurrently interleaving requests compete with a well defined ordering relation to produce a new snapshot.