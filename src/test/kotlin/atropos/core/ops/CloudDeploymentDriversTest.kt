/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.ops

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-cloud-deploy-01",
    guards = ["SD12-AF-02"],
    statement = "If a deployment is reported as live, then the files were uploaded, the service finished it and its address answered 200.",
    hit = "The service receives every public file, and the result follows what the service and the address say.",
    miss = "An address nobody deployed to is reported as live, or a hidden file or a secret is published.",
    reviewBy = "2027-06-23"
)
class CloudDeploymentDriversTest
