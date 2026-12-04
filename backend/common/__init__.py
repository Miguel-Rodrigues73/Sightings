"""Small helpers shared by every Sightings microservice.

Each service copies this package into its own image at build time, so services stay
independently deployable: there is no shared runtime component, only shared source.
"""
